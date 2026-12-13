package com.medivault.backend;

import com.medivault.backend.model.Doctor;
import com.medivault.backend.model.Document;
import com.medivault.backend.model.DocumentShare;
import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.DoctorRepository;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

// Patients manage who can see their records; doctors open what was shared with them.
@Controller
public class SharingController {

    private static final List<String> PERMISSION_TYPES = List.of("VIEW", "DOWNLOAD");

    private final DocumentShareRepository shareRepository;
    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final DoctorRepository doctorRepository;
    private final SharingService sharing;
    private final AuditTrail audit;
    private final FileStorageService fileStorage;
    private final DisplayFormat format;

    public SharingController(DocumentShareRepository shareRepository, DocumentRepository documentRepository,
                             UserRepository userRepository, DoctorRepository doctorRepository, SharingService sharing,
                             AuditTrail audit, FileStorageService fileStorage, DisplayFormat format) {
        this.shareRepository = shareRepository;
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.doctorRepository = doctorRepository;
        this.sharing = sharing;
        this.audit = audit;
        this.fileStorage = fileStorage;
        this.format = format;
    }

    // Kept so that old links still work.
    @GetMapping("/shared")
    public String shared(@RequestAttribute("me") User me) {
        return me.getRole() == UserRole.DOCTOR ? "redirect:/doctor/records" : "redirect:/access";
    }

    @GetMapping("/access")
    public String access(@RequestAttribute("me") User me, @RequestParam(defaultValue = "") String search, Model model) {
        model.addAttribute("search", search);
        model.addAttribute("doctors", doctorRepository.search(search.trim()));
        model.addAttribute("records", documentRepository.findAllByPatientUserIdOrderByCreatedAtDesc(me.getId()));
        model.addAttribute("shares", shareRepository.findAllByPatientUserIdOrderByGrantedAtDesc(me.getId()));
        model.addAttribute("now", Instant.now());
        return "access";
    }

    // Shows what is about to be shared, so the patient can confirm it.
    @PostMapping("/access/confirm")
    public String confirm(@RequestAttribute("me") User me, @RequestParam(required = false) Long doctorId,
                          @RequestParam(required = false) List<Long> recordIds,
                          @RequestParam(defaultValue = "VIEW") String permissionType,
                          @RequestParam(defaultValue = "") String expires, Model model, RedirectAttributes flash) {
        Doctor doctor = doctorId == null ? null : doctorRepository.findById(doctorId).orElse(null);
        if (doctor == null || recordIds == null || recordIds.isEmpty()) {
            flash.addFlashAttribute("error", "Choose a doctor and at least one record.");
            return "redirect:/access";
        }
        User doctorUser = userRepository.findById(doctor.getUser().getId()).orElseThrow();
        String problem = problemWith(me, doctorUser, permissionType, expires);
        if (problem != null) {
            flash.addFlashAttribute("error", problem);
            return "redirect:/access";
        }
        model.addAttribute("doctorId", doctor.getId());
        model.addAttribute("doctorName", doctorUser.getName());
        model.addAttribute("records", ownedRecords(me, recordIds));
        model.addAttribute("permissionType", permissionType);
        model.addAttribute("expires", expires);
        model.addAttribute("expiry", expiry(expires));
        return "confirm";
    }

    @PostMapping("/access/grant")
    public String grant(@RequestAttribute("me") User me, @RequestParam Long doctorId,
                        @RequestParam List<Long> recordIds, @RequestParam String permissionType,
                        @RequestParam(defaultValue = "") String expires, RedirectAttributes flash) {
        Doctor doctor = doctorRepository.findById(doctorId).orElseThrow(() -> WebUtils.notFound("Doctor not found."));
        User doctorUser = userRepository.findById(doctor.getUser().getId()).orElseThrow();
        String problem = problemWith(me, doctorUser, permissionType, expires);
        if (problem != null) {
            flash.addFlashAttribute("error", problem);
            return "redirect:/access";
        }
        sharing.grant(me, ownedRecords(me, recordIds), doctorUser, permissionType, expiry(expires));
        flash.addFlashAttribute("notice", "Access granted.");
        return "redirect:/access";
    }

    // The short form on a record's own page: share one record with a doctor's email address.
    @PostMapping("/documents/{id}/share")
    public String share(@RequestAttribute("me") User me, @PathVariable Long id, @RequestParam String email,
                        @RequestParam(defaultValue = "DOWNLOAD") String permissionType,
                        @RequestParam(defaultValue = "") String expires, RedirectAttributes flash) {
        List<Document> record = ownedRecords(me, List.of(id));
        User doctor = userRepository.findByEmailIgnoreCase(email.trim().toLowerCase(Locale.ROOT)).orElse(null);
        String problem = doctor == null ? "No user exists with that email."
                : problemWith(me, doctor, permissionType, expires);
        if (problem != null) {
            flash.addFlashAttribute("error", problem);
        } else {
            sharing.grant(me, record, doctor, permissionType, expiry(expires));
            flash.addFlashAttribute("notice", "Document shared with the doctor.");
        }
        return "redirect:/documents/" + id;
    }

    @PostMapping("/shares/{id}/revoke")
    public String revoke(@RequestAttribute("me") User me, @PathVariable Long id, RedirectAttributes flash) {
        DocumentShare share = shareRepository.findByIdAndPatientUserId(id, me.getId())
                .orElseThrow(() -> WebUtils.notFound("Shared document not found."));
        sharing.revoke(share);
        flash.addFlashAttribute("notice", "Access revoked.");
        return "redirect:/access";
    }

    @GetMapping("/shares/{id}")
    public String show(@RequestAttribute("me") User me, @PathVariable Long id, Model model) {
        model.addAttribute("share", received(id, me));
        return "share";
    }

    @GetMapping("/shares/{id}/download")
    public ResponseEntity<Resource> download(@RequestAttribute("me") User me, @PathVariable Long id) {
        DocumentShare share = received(id, me);
        if (!share.canDownload()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "The patient allowed viewing only.");
        }
        return send(share, "SHARE_DOWNLOADED", false);
    }

    @GetMapping("/shares/{id}/view")
    public ResponseEntity<Resource> view(@RequestAttribute("me") User me, @PathVariable Long id) {
        return send(received(id, me), "SHARE_VIEWED", true);
    }

    // Gives the first reason the share is not allowed, or null if it is fine.
    private String problemWith(User patient, User doctor, String permissionType, String expires) {
        if (doctor.getRole() != UserRole.DOCTOR) {
            return "That is not a doctor's account. Records can only be shared with doctors.";
        }
        if (Objects.equals(doctor.getId(), patient.getId())) {
            return "You cannot share a document with yourself.";
        }
        if (!PERMISSION_TYPES.contains(permissionType)) {
            return "Choose a permission type.";
        }
        if (expires.isBlank()) {
            return null;
        }
        try {
            return format.instant(expires).isAfter(Instant.now()) ? null : "Choose a future date and time.";
        } catch (DateTimeParseException exception) {
            return "Enter a valid date and time, or leave it blank.";
        }
    }

    private Instant expiry(String expires) {
        return expires.isBlank() ? null : format.instant(expires);
    }

    // Fails for any record that is not the patient's own.
    private List<Document> ownedRecords(User me, List<Long> ids) {
        return ids.stream().distinct()
                .map(id -> documentRepository.findByIdAndPatientUserId(id, me.getId())
                        .orElseThrow(() -> WebUtils.notFound("Document not found.")))
                .toList();
    }

    // Checked on every request: the right doctor, and a permission that is still active.
    private DocumentShare received(Long id, User me) {
        return shareRepository.findById(id)
                .filter(share -> share.isActive(Instant.now())
                        && Objects.equals(share.getRecipient().getId(), me.getId()))
                .orElseThrow(() -> WebUtils.notFound("Shared document not found."));
    }

    private ResponseEntity<Resource> send(DocumentShare share, String action, boolean inline) {
        byte[] data = fileStorage.read(share.getDocument().getStoredName());
        if (data == null) {
            throw WebUtils.notFound("Shared document not found.");
        }
        audit.record(share.getRecipient(), action, "healthrecords", share.getDocument().getId(),
                share.getPatient().getId());
        return WebUtils.file(share.getDocument(), data, inline);
    }
}
