package com.medivault.backend;

import com.medivault.backend.model.*;
import com.medivault.backend.repository.AuditLogRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.UserRepository;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/shares")
public class SharingController {

    private final DocumentShareRepository shareRepository;
    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final FileStore fileStore;

    @Autowired
    public SharingController(DocumentShareRepository shareRepository, DocumentRepository documentRepository,
                             UserRepository userRepository, AuditLogRepository auditLogRepository,
                             FileStore fileStore) {
        this.shareRepository = shareRepository;
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
        this.fileStore = fileStore;
    }

    SharingController(DocumentShareRepository shareRepository, DocumentRepository documentRepository,
                      UserRepository userRepository, AuditLogRepository auditLogRepository, Path storageRoot) {
        this(shareRepository, documentRepository, userRepository, auditLogRepository,
                new DiskFileStore(storageRoot));
    }

    @PostMapping
    @Transactional
    public ResponseEntity<?> share(@RequestParam Long documentId,
                                   @RequestParam String recipientEmail,
                                   @RequestParam(required = false) String expiresAt,
                                   HttpSession session) {
        Long patientId = userId(session);
        if (patientId == null) return unauthorized();
        Document document = documentRepository.findByIdAndOwnerId(documentId, patientId).orElse(null);
        User recipient = userRepository.findByEmailIgnoreCase(recipientEmail.trim().toLowerCase(Locale.ROOT)).orElse(null);
        if (document == null) return documentNotFound();
        if (recipient == null) return recipientNotFound();
        if (recipient.getRole() != UserRole.DOCTOR) return forbidden("Records can only be shared with an authorized doctor.");

        Instant expiry;
        try {
            expiry = expiresAt == null || expiresAt.isBlank() ? null : Instant.parse(expiresAt);
        } catch (Exception exception) {
            return badRequest("Expiration must be an ISO-8601 timestamp.");
        }
        if (expiry != null && !expiry.isAfter(Instant.now())) {
            return badRequest("Expiration must be in the future.");
        }
        User patient = document.getOwner();
        if (java.util.Objects.equals(recipient.getId(), patientId) && recipient.getId() != null) {
            return badRequest("You cannot share a document with yourself.");
        }
        // Sharing again replaces the earlier consent, so one revoke always removes access.
        if (recipient.getId() != null) {
            shareRepository.findAllByDocumentIdAndRecipientIdAndRevokedAtIsNull(documentId, recipient.getId())
                    .forEach(previous -> previous.revoke(Instant.now()));
        }
        DocumentShare share = shareRepository.save(
                new DocumentShare(document, patient, recipient, Instant.now(), expiry));
        auditLogRepository.save(new AuditLog("SHARE_GRANTED", patient, document, Instant.now(),
                "Shared with authorized doctor."));
        return ResponseEntity.status(HttpStatus.CREATED).body(ShareResponse.from(share));
    }

    @GetMapping("/incoming")
    public ResponseEntity<?> incoming(HttpSession session) {
        Long recipientId = userId(session);
        if (recipientId == null) return unauthorized();
        List<ShareResponse> shares = shareRepository.findAllByRecipientIdOrderByConsentedAtDesc(recipientId)
                .stream().filter(share -> share.isActive(Instant.now())).map(ShareResponse::from).toList();
        return ResponseEntity.ok(shares);
    }

    @GetMapping("/outgoing")
    public ResponseEntity<?> outgoing(HttpSession session) {
        Long patientId = userId(session);
        if (patientId == null) return unauthorized();
        return ResponseEntity.ok(shareRepository.findAllByPatientIdOrderByConsentedAtDesc(patientId)
                .stream().filter(share -> share.isActive(Instant.now())).map(ShareResponse::from).toList());
    }

    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<?> revoke(@PathVariable Long id, HttpSession session) {
        Long patientId = userId(session);
        if (patientId == null) return unauthorized();
        DocumentShare share = shareRepository.findByIdAndPatientId(id, patientId).orElse(null);
        if (share == null) return notFound();
        share.revoke(Instant.now());
        shareRepository.save(share);
        auditLogRepository.save(new AuditLog("SHARE_REVOKED", share.getPatient(), share.getDocument(), Instant.now(),
                "Patient revoked document access."));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<?> download(@PathVariable Long id, HttpSession session) {
        Long recipientId = userId(session);
        if (recipientId == null) return unauthorized();
        DocumentShare share = shareRepository.findById(id).orElse(null);
        if (share == null || !share.isActive(Instant.now())
                || !java.util.Objects.equals(share.getRecipient().getId(), recipientId)) {
            return notFound();
        }
        Document document = share.getDocument();
        byte[] data;
        try {
            data = fileStore.read(document.getFilePath());
        } catch (java.io.IOException exception) {
            data = null;
        }
        if (data == null) return notFound();
        auditLogRepository.save(new AuditLog("SHARE_DOWNLOADED", share.getRecipient(), document, Instant.now(),
                "Downloaded through active patient consent."));
        try {
            Resource resource = new ByteArrayResource(data);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(document.getContentType() == null
                            ? MediaType.APPLICATION_OCTET_STREAM_VALUE : document.getContentType()))
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.attachment().filename(document.getFilename()).build().toString())
                    .body(resource);
        } catch (IllegalArgumentException exception) {
            return notFound();
        }
    }

    private static Long userId(HttpSession session) {
        Object value = session.getAttribute("userId");
        return value instanceof Long ? (Long) value : null;
    }

    private static ResponseEntity<Map<String, String>> unauthorized() {
        return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
    }

    private static ResponseEntity<Map<String, String>> notFound() {
        return error(HttpStatus.NOT_FOUND, "Shared document not found.");
    }

    private static ResponseEntity<Map<String, String>> documentNotFound() {
        return error(HttpStatus.NOT_FOUND, "Document not found or it does not belong to you.");
    }

    private static ResponseEntity<Map<String, String>> recipientNotFound() {
        return error(HttpStatus.NOT_FOUND, "No user exists with that recipient email.");
    }

    private static ResponseEntity<Map<String, String>> forbidden(String message) {
        return error(HttpStatus.FORBIDDEN, message);
    }

    private static ResponseEntity<Map<String, String>> badRequest(String message) {
        return error(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }

    public record ShareResponse(Long id, Long documentId, String title, String filename, String patientEmail,
                                String recipientEmail,
                                String expiresAt, String consentedAt) {
        static ShareResponse from(DocumentShare share) {
            return new ShareResponse(share.getId(), share.getDocument().getId(), share.getDocument().getTitle(),
                    share.getDocument().getFilename(), share.getPatient().getEmail(), share.getRecipient().getEmail(),
                    share.getExpiresAt() == null ? null : share.getExpiresAt().toString(),
                    share.getConsentedAt().toString());
        }
    }
}
