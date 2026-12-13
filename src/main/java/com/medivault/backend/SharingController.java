package com.medivault.backend;

import com.medivault.backend.model.Document;
import com.medivault.backend.model.DocumentShare;
import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

// Sharing documents with doctors.
@Controller
public class SharingController {

    private final DocumentShareRepository shareRepository;
    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final AuditTrail audit;
    private final Profiles profiles;
    private final FileStorageService fileStorage;
    private final DisplayFormat format;

    public SharingController(DocumentShareRepository shareRepository, DocumentRepository documentRepository,
                             UserRepository userRepository, AuditTrail audit, Profiles profiles,
                             FileStorageService fileStorage, DisplayFormat format) {
        this.shareRepository = shareRepository;
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.audit = audit;
        this.profiles = profiles;
        this.fileStorage = fileStorage;
        this.format = format;
    }

    // Doctors see what was shared with them; everyone else sees what they shared.
    @GetMapping("/shared")
    public String shared(@RequestAttribute("me") User me, Model model) {
        List<DocumentShare> shares = me.getRole() == UserRole.DOCTOR
                ? shareRepository.findAllByDoctorUserIdOrderByGrantedAtDesc(me.getId())
                : shareRepository.findAllByPatientUserIdOrderByGrantedAtDesc(me.getId());
        model.addAttribute("shares", shares.stream().filter(share -> share.isActive(Instant.now())).toList());
        return "shared";
    }

    @Transactional
    @PostMapping("/documents/{id}/share")
    public String share(@RequestAttribute("me") User me, @PathVariable Long id, @RequestParam String email,
                        @RequestParam(defaultValue = "") String expires, RedirectAttributes flash) {
        Document document = documentRepository.findByIdAndPatientUserId(id, me.getId())
                .orElseThrow(() -> WebUtils.notFound("Document not found."));
        User doctor = userRepository.findByEmailIgnoreCase(email.trim().toLowerCase(Locale.ROOT)).orElse(null);
        Instant expiry = null;
        String problem = null;
        try {
            if (!expires.isBlank()) {
                expiry = format.instant(expires);
            }
        } catch (DateTimeParseException exception) {
            problem = "Enter a valid date and time, or leave it blank.";
        }
        if (doctor == null) {
            problem = "No user exists with that email.";
        } else if (doctor.getRole() != UserRole.DOCTOR) {
            problem = "Records can only be shared with an authorized doctor.";
        } else if (Objects.equals(doctor.getId(), me.getId())) {
            problem = "You cannot share a document with yourself.";
        } else if (expiry != null && !expiry.isAfter(Instant.now())) {
            problem = "Choose a future date and time.";
        }
        if (problem != null) {
            flash.addFlashAttribute("error", problem);
            return "redirect:/documents/" + id;
        }
        // Sharing again cancels the old share first.
        shareRepository.findAllByDocumentIdAndDoctorUserId(id, doctor.getId()).forEach(DocumentShare::revoke);
        shareRepository.save(new DocumentShare(document, profiles.patient(me), profiles.doctor(doctor), expiry));
        audit.record(me, "SHARE_GRANTED", "healthrecords", id, doctor.getId());
        flash.addFlashAttribute("notice", "Document shared with the doctor.");
        return "redirect:/documents/" + id;
    }

    @Transactional
    @PostMapping("/shares/{id}/revoke")
    public String revoke(@RequestAttribute("me") User me, @PathVariable Long id, RedirectAttributes flash) {
        DocumentShare share = shareRepository.findByIdAndPatientUserId(id, me.getId())
                .orElseThrow(() -> WebUtils.notFound("Shared document not found."));
        share.revoke();
        shareRepository.save(share);
        audit.record(me, "SHARE_REVOKED", "healthrecords", share.getDocument().getId(), share.getRecipient().getId());
        flash.addFlashAttribute("notice", "Access revoked.");
        return "redirect:/shared";
    }

    @GetMapping("/shares/{id}")
    public String show(@RequestAttribute("me") User me, @PathVariable Long id, Model model) {
        model.addAttribute("share", received(id, me));
        return "share";
    }

    @GetMapping("/shares/{id}/download")
    public ResponseEntity<Resource> download(@RequestAttribute("me") User me, @PathVariable Long id) {
        return send(received(id, me), false);
    }

    @GetMapping("/shares/{id}/view")
    public ResponseEntity<Resource> view(@RequestAttribute("me") User me, @PathVariable Long id) {
        return send(received(id, me), true);
    }

    // Only the doctor it was shared with, and only while the share is active.
    private DocumentShare received(Long id, User me) {
        return shareRepository.findById(id)
                .filter(share -> share.isActive(Instant.now())
                        && Objects.equals(share.getRecipient().getId(), me.getId()))
                .orElseThrow(() -> WebUtils.notFound("Shared document not found."));
    }

    private ResponseEntity<Resource> send(DocumentShare share, boolean inline) {
        byte[] data = fileStorage.read(share.getDocument().getStoredName());
        if (data == null) {
            throw WebUtils.notFound("Shared document not found.");
        }
        audit.record(share.getRecipient(), "SHARE_DOWNLOADED", "healthrecords", share.getDocument().getId(),
                share.getPatient().getId());
        return WebUtils.file(share.getDocument(), data, inline);
    }
}
