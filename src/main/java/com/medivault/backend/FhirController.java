package com.medivault.backend;

import com.medivault.backend.model.Document;
import com.medivault.backend.model.DocumentShare;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/fhir")
public class FhirController {
    private final UserRepository userRepository;
    private final DocumentRepository documentRepository;
    private final DocumentShareRepository shareRepository;
    private final FileStore fileStore;

    public FhirController(UserRepository userRepository, DocumentRepository documentRepository,
                          DocumentShareRepository shareRepository,
                          FileStore fileStore) {
        this.fileStore = fileStore;
        this.userRepository = userRepository;
        this.documentRepository = documentRepository;
        this.shareRepository = shareRepository;
    }

    @GetMapping("/Patient/{id}")
    public ResponseEntity<?> patient(@PathVariable Long id, HttpSession session) {
        User current = currentUser(session);
        if (current == null) return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        if (!Objects.equals(current.getId(), id)) return error(HttpStatus.FORBIDDEN, "Patient access denied.");
        User user = userRepository.findById(id).orElse(null);
        return user == null ? error(HttpStatus.NOT_FOUND, "Patient not found.") :
                ResponseEntity.ok(Map.of("resourceType", "Patient", "id", "medivault-" + user.getId(),
                        "identifier", List.of(Map.of("system", "urn:medivault:user", "value", String.valueOf(user.getId()))),
                        "name", List.of(Map.of("text", user.getName())), "telecom",
                        List.of(Map.of("system", "email", "value", user.getEmail()))));
    }

    @GetMapping("/DocumentReference/{id}")
    public ResponseEntity<?> documentReference(@PathVariable Long id, HttpSession session) {
        User current = currentUser(session);
        Document document = accessibleDocument(id, current);
        if (current == null) return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        if (document == null) return error(HttpStatus.NOT_FOUND, "Document not found.");
        return ResponseEntity.ok(Map.of("resourceType", "DocumentReference", "id", "medivault-" + document.getId(),
                "status", "current", "subject", Map.of("reference", "Patient/medivault-" + document.getOwner().getId()),
                "date", document.getUploadTimestamp().toString(), "description", document.getTitle(),
                "content", List.of(Map.of("attachment", Map.of("contentType", document.getContentType(),
                        "url", "/api/fhir/Binary/" + document.getId(), "title", document.getFilename())))));
    }

    @GetMapping("/Binary/{id}")
    public ResponseEntity<?> binary(@PathVariable Long id, HttpSession session) {
        User current = currentUser(session);
        Document document = accessibleDocument(id, current);
        if (current == null) return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        if (document == null) return error(HttpStatus.NOT_FOUND, "Document not found.");
        byte[] data;
        try {
            data = fileStore.read(document.getFilePath());
        } catch (java.io.IOException exception) {
            data = null;
        }
        if (data == null) return error(HttpStatus.NOT_FOUND, "Document file not found.");
        try {
            Resource resource = new ByteArrayResource(data);
            return ResponseEntity.ok().contentType(MediaType.parseMediaType(document.getContentType())).body(resource);
        } catch (IllegalArgumentException exception) {
            return error(HttpStatus.NOT_FOUND, "Document file not found.");
        }
    }

    private Document accessibleDocument(Long id, User current) {
        if (current == null) return null;
        Document owned = documentRepository.findByIdAndOwnerId(id, current.getId()).orElse(null);
        if (owned != null) return owned;
        return shareRepository.findAllByDocumentIdAndRecipientIdAndRevokedAtIsNull(id, current.getId()).stream()
                .filter(share -> share.isActive(Instant.now())).map(DocumentShare::getDocument)
                .findFirst().orElse(null);
    }

    private User currentUser(HttpSession session) {
        Object value = session.getAttribute("userId");
        return value instanceof Long id ? userRepository.findById(id).orElse(null) : null;
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }
}
