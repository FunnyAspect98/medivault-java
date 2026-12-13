package com.medivault.backend;

import com.medivault.backend.model.AuditLog;
import com.medivault.backend.model.Document;
import com.medivault.backend.model.DocumentShare;
import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.AuditLogRepository;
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
    private final AuditLogRepository auditLogRepository;
    private final FileStorageService fileStore;
    private final DisplayFormat format;

    public SharingController(DocumentShareRepository shareRepository, DocumentRepository documentRepository,
                             UserRepository userRepository, AuditLogRepository auditLogRepository,
                             FileStorageService fileStore, DisplayFormat format) {
        this.shareRepository = shareRepository;
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
        this.fileStore = fileStore;
        this.format = format;
    }

    // Doctors see what was shared with them; everyone else sees what they shared.
    @GetMapping("/shared")
    public String shared(@RequestAttribute("me") User me, Model model) {
        List<DocumentShare> shares = me.getRole() == UserRole.DOCTOR
                ? shareRepository.findAllByRecipientIdOrderByConsentedAtDesc(me.getId())
                : shareRepository.findAllByPatientIdOrderByConsentedAtDesc(me.getId());
        model.addAttribute("shares", shares.stream().filter(share -> share.isActive(Instant.now())).toList());
        return "shared";
    }

    @Transactional
    @PostMapping("/documents/{id}/share")
    public String share(@RequestAttribute("me") User me, @PathVariable Long id, @RequestParam String email,
                        @RequestParam(defaultValue = "") String expires, RedirectAttributes flash) {
        Document document = documentRepository.findByIdAndOwnerId(id, me.getId())
                .orElseThrow(() -> WebUtils.notFound("Document not found."));
        User doctor = userRepository.findByEmailIgnoreCase(email.trim().toLowerCase(Locale.ROOT)).orElse(null);
        Instant expiry = null;
        String problem = null;
        try {
            if (!expires.isBlank()) expiry = format.instant(expires);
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
        shareRepository.findAllByDocumentIdAndRecipientIdAndRevokedAtIsNull(id, doctor.getId())
                .forEach(previous -> previous.revoke(Instant.now()));
        shareRepository.save(new DocumentShare(document, me, doctor, Instant.now(), expiry));
        auditLogRepository.save(new AuditLog("SHARE_GRANTED", me, document, Instant.now(),
                "Shared with authorized doctor."));
        flash.addFlashAttribute("notice", "Document shared with the doctor.");
        return "redirect:/documents/" + id;
    }

    @Transactional
    @PostMapping("/shares/{id}/revoke")
    public String revoke(@RequestAttribute("me") User me, @PathVariable Long id, RedirectAttributes flash) {
        DocumentShare share = shareRepository.findByIdAndPatientId(id, me.getId())
                .orElseThrow(() -> WebUtils.notFound("Shared document not found."));
        share.revoke(Instant.now());
        shareRepository.save(share);
        auditLogRepository.save(new AuditLog("SHARE_REVOKED", me, share.getDocument(), Instant.now(),
                "Patient revoked document access."));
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
        byte[] data = fileStore.read(share.getDocument().getFilePath());
        if (data == null) throw WebUtils.notFound("Shared document not found.");
        auditLogRepository.save(new AuditLog("SHARE_DOWNLOADED", share.getRecipient(), share.getDocument(),
                Instant.now(), "Downloaded through active patient consent."));
        return WebUtils.file(share.getDocument(), data, inline);
    }
}
