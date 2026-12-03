package com.medivault.backend;

import com.medivault.backend.model.Document;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.AuditLogRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/documents")
@SuppressWarnings("null")
public class DocumentController {

    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024;
    private static final List<String> ALLOWED_TYPES = List.of("application/pdf", "image/jpeg", "image/png");

    private final DocumentRepository documentRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;
    private final DocumentShareRepository documentShareRepository;
    private final FileStore fileStore;

    @Autowired
    public DocumentController(DocumentRepository documentRepository, UserRepository userRepository,
                               AuditLogRepository auditLogRepository, DocumentShareRepository documentShareRepository,
                               FileStore fileStore) {
        this.documentRepository = documentRepository;
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
        this.documentShareRepository = documentShareRepository;
        this.fileStore = fileStore;
    }

    DocumentController(DocumentRepository documentRepository, UserRepository userRepository, Path storageRoot) {
        this(documentRepository, userRepository, null, null, storageRoot);
    }

    DocumentController(DocumentRepository documentRepository, UserRepository userRepository,
                       AuditLogRepository auditLogRepository, DocumentShareRepository documentShareRepository, Path storageRoot) {
        this(documentRepository, userRepository, auditLogRepository, documentShareRepository,
                new DiskFileStore(storageRoot));
    }

    @GetMapping
    public ResponseEntity<?> list(HttpSession session) {
        Long userId = authenticatedUserId(session);
        if (userId == null) return unauthorized();
        return ResponseEntity.ok(documentRepository.findAllByOwnerIdOrderByDocumentDateDesc(userId)
                .stream().map(DocumentResponse::from).toList());
    }

    @Transactional
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam String title,
            @RequestParam String category,
            @RequestParam String documentDate,
            @RequestParam(defaultValue = "") String provider,
            @RequestParam(defaultValue = "") String notes,
            HttpSession session) {
        Long userId = authenticatedUserId(session);
        if (userId == null) return unauthorized();
        if (file.isEmpty() || file.getSize() > MAX_FILE_SIZE || !ALLOWED_TYPES.contains(file.getContentType())) {
            return error(HttpStatus.BAD_REQUEST, "Choose a non-empty PDF, JPG, or PNG file up to 10 MB.");
        }

        LocalDate parsedDate = parseDate(documentDate);
        String invalid = metadataError(title, category, parsedDate, provider, notes);
        if (invalid != null) return error(HttpStatus.BAD_REQUEST, invalid);
        if (!matchesDeclaredType(file)) {
            return error(HttpStatus.BAD_REQUEST, "The file content does not match a PDF, JPG, or PNG file.");
        }

        User owner = userRepository.findById(userId).orElse(null);
        if (owner == null) return unauthorized();

        String originalFilename = sanitizeFilename(file.getOriginalFilename());
        String storageName = UUID.randomUUID() + "-" + originalFilename;
        try {
            fileStore.save(storageName, file.getBytes());
            Document document = new Document(owner, title.trim(), category.trim(), originalFilename,
                    storageName, parsedDate, java.time.Instant.now(), provider.trim(), file.getSize(),
                    file.getContentType(), notes.trim());
            Document saved;
            try {
                saved = documentRepository.save(document);
            } catch (RuntimeException exception) {
                fileStore.delete(storageName);
                throw exception;
            }
            audit("DOCUMENT_UPLOADED", owner, saved, "Uploaded by document owner.");
            return ResponseEntity.status(HttpStatus.CREATED).body(DocumentResponse.from(saved));
        } catch (IOException exception) {
            return error(HttpStatus.INTERNAL_SERVER_ERROR, "The document could not be stored.");
        }
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<?> download(@PathVariable Long id, HttpSession session) {
        Document document = ownedDocument(id, session);
        if (document == null) return notFoundOrUnauthorized(session);
        byte[] data;
        try {
            data = fileStore.read(document.getFilePath());
        } catch (IOException exception) {
            data = null;
        }
        if (data == null) return error(HttpStatus.NOT_FOUND, "Document file not found.");
        if (auditLogRepository != null) {
            auditLogRepository.save(new com.medivault.backend.model.AuditLog(
                    "DOCUMENT_DOWNLOADED", document.getOwner(), document, java.time.Instant.now(),
                    "Downloaded by document owner."));
        }
        try {
            Resource resource = new ByteArrayResource(data);
            return ResponseEntity.ok()
                    .contentType(MediaType.parseMediaType(document.getContentType() == null
                            ? MediaType.APPLICATION_OCTET_STREAM_VALUE : document.getContentType()))
                    .header(HttpHeaders.CONTENT_DISPOSITION,
                            ContentDisposition.attachment().filename(document.getFilename()).build().toString())
                    .body(resource);
        } catch (IllegalArgumentException exception) {
            return error(HttpStatus.NOT_FOUND, "Document file not found.");
        }
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @RequestParam String title,
                                    @RequestParam String category,
                                    @RequestParam String documentDate,
                                    @RequestParam(defaultValue = "") String provider,
                                    @RequestParam(defaultValue = "") String notes,
                                    HttpSession session) {
        Document document = ownedDocument(id, session);
        if (document == null) return notFoundOrUnauthorized(session);
        LocalDate parsedDate = parseDate(documentDate);
        String invalid = metadataError(title, category, parsedDate, provider, notes);
        if (invalid != null) return error(HttpStatus.BAD_REQUEST, invalid);
        document.updateMetadata(title.trim(), category.trim(), provider.trim(), parsedDate, notes.trim());
        return ResponseEntity.ok(DocumentResponse.from(documentRepository.save(document)));
    }

    @Transactional
    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id, HttpSession session) {
        Document document = ownedDocument(id, session);
        if (document == null) return notFoundOrUnauthorized(session);
        try {
            fileStore.delete(document.getFilePath());
        } catch (IOException exception) {
            return error(HttpStatus.INTERNAL_SERVER_ERROR, "The document file could not be removed.");
        }
        if (documentShareRepository != null) documentShareRepository.deleteAllByDocumentId(document.getId());
        if (auditLogRepository != null) auditLogRepository.clearDocumentReference(document.getId());
        documentRepository.delete(document);
        audit("DOCUMENT_DELETED", document.getOwner(), null, "Owner deleted a document.");
        return ResponseEntity.noContent().build();
    }

    private void audit(String action, User actor, Document document, String details) {
        if (auditLogRepository != null) {
            auditLogRepository.save(new com.medivault.backend.model.AuditLog(
                    action, actor, document, java.time.Instant.now(), details));
        }
    }

    private static String metadataError(String title, String category, LocalDate date, String provider, String notes) {
        if (isBlank(title) || isBlank(category) || date == null) {
            return "Title, category, and a valid document date are required.";
        }
        if (date.isAfter(LocalDate.now().plusDays(1))) return "The document date cannot be in the future.";
        if (title.trim().length() > 200 || category.trim().length() > 100 || provider.trim().length() > 200) {
            return "Title, category, or provider is too long.";
        }
        return notes.trim().length() > 500 ? "Notes can be up to 500 characters." : null;
    }

    /** The browser-supplied content type can be faked, so check the first bytes of the file too. */
    private static boolean matchesDeclaredType(MultipartFile file) {
        byte[] signature = switch (String.valueOf(file.getContentType())) {
            case "application/pdf" -> new byte[]{'%', 'P', 'D', 'F', '-'};
            case "image/png" -> new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
            case "image/jpeg" -> new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff};
            default -> null;
        };
        if (signature == null) return false;
        try (var input = file.getInputStream()) {
            return java.util.Arrays.equals(input.readNBytes(signature.length), signature);
        } catch (IOException exception) {
            return false;
        }
    }

    private Document ownedDocument(Long id, HttpSession session) {
        Long userId = authenticatedUserId(session);
        return userId == null ? null : documentRepository.findByIdAndOwnerId(id, userId).orElse(null);
    }

    private static Long authenticatedUserId(HttpSession session) {
        Object value = session.getAttribute("userId");
        return value instanceof Long ? (Long) value : null;
    }

    private static ResponseEntity<Map<String, String>> unauthorized() {
        return error(HttpStatus.UNAUTHORIZED, "Please sign in to access documents.");
    }

    private static ResponseEntity<Map<String, String>> notFoundOrUnauthorized(HttpSession session) {
        return authenticatedUserId(session) == null
                ? unauthorized()
                : error(HttpStatus.NOT_FOUND, "Document not found.");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status.value()).body(Map.of("message", message));
    }

    private static LocalDate parseDate(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException | NullPointerException exception) {
            return null;
        }
    }

    private static String sanitizeFilename(String filename) {
        String safe = Paths.get(filename == null ? "document" : filename).getFileName().toString()
                .replaceAll("[^a-zA-Z0-9._-]", "_");
        return safe.isBlank() ? "document" : safe;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    public record DocumentResponse(Long id, String title, String category, String filename, String provider,
                                   String fileType, long size, String documentDate, String uploadDate, String notes) {
        static DocumentResponse from(Document document) {
            String contentType = document.getContentType() == null ? "application/octet-stream" : document.getContentType();
            String fileType = contentType.substring(contentType.indexOf('/') + 1).toUpperCase(Locale.ROOT);
            return new DocumentResponse(document.getId(), document.getTitle(), document.getCategory(),
                    document.getFilename(), document.getProvider() == null ? "" : document.getProvider(), fileType,
                    document.getFileSize() == null ? 0 : document.getFileSize(),
                    document.getDocumentDate().toString(), document.getUploadTimestamp().toString(),
                    document.getNotes());
        }
    }
}
