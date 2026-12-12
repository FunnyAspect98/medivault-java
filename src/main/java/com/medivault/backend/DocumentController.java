package com.medivault.backend;

import com.medivault.backend.model.AuditLog;
import com.medivault.backend.model.Document;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.AuditLogRepository;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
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
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

// Dashboard, document list, upload, edit, delete and download.
@Controller
public class DocumentController {

    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024;

    private final DocumentRepository documentRepository;
    private final AuditLogRepository auditLogRepository;
    private final DocumentShareRepository shareRepository;
    private final FileStore fileStore;
    private final Format format;

    public DocumentController(DocumentRepository documentRepository, AuditLogRepository auditLogRepository,
                              DocumentShareRepository shareRepository, FileStore fileStore, Format format) {
        this.documentRepository = documentRepository;
        this.auditLogRepository = auditLogRepository;
        this.shareRepository = shareRepository;
        this.fileStore = fileStore;
        this.format = format;
    }

    @GetMapping("/")
    public String dashboard(@RequestAttribute("me") User me, Model model) {
        List<Document> documents = owned(me);
        model.addAttribute("total", documents.size());
        model.addAttribute("prescriptions", count(documents, "Prescriptions"));
        model.addAttribute("labReports", count(documents, "Lab Reports"));
        model.addAttribute("vaccinations", count(documents, "Vaccination Records"));
        model.addAttribute("documents", documents.stream()
                .sorted(Comparator.comparing(Document::getUploadTimestamp).reversed()).limit(5).toList());
        return "dashboard";
    }

    @GetMapping("/documents")
    public String list(@RequestAttribute("me") User me, @RequestParam(defaultValue = "") String search,
                       @RequestParam(defaultValue = "") String category,
                       @RequestParam(defaultValue = "new") String sort, Model model) {
        List<Document> all = owned(me);
        String term = search.trim().toLowerCase(Locale.ROOT);
        Comparator<Document> order = Comparator.comparing(Document::getDocumentDate);
        model.addAttribute("documents", all.stream()
                .filter(d -> category.isEmpty() || d.getCategory().equals(category))
                .filter(d -> (d.getTitle() + " " + d.getProvider() + " " + d.getNotes() + " " + d.getFilename())
                        .toLowerCase(Locale.ROOT).contains(term))
                .sorted(sort.equals("old") ? order : order.reversed()).toList());
        model.addAttribute("total", all.size());
        model.addAttribute("search", search);
        model.addAttribute("category", category);
        model.addAttribute("sort", sort);
        return "documents";
    }

    @GetMapping("/upload")
    public String uploadPage() {
        return "form";
    }

    @Transactional
    @PostMapping("/upload")
    public String upload(@RequestAttribute("me") User me, @RequestParam MultipartFile file,
                         @RequestParam String title, @RequestParam String category, @RequestParam String documentDate,
                         @RequestParam(defaultValue = "") String provider,
                         @RequestParam(defaultValue = "") String notes,
                         Model model, RedirectAttributes flash) throws IOException {
        LocalDate date = parseDate(documentDate);
        String problem = file.isEmpty() || file.getSize() > MAX_FILE_SIZE || !hasValidContent(file)
                ? "Choose a PDF, JPG or PNG file up to 10 MB."
                : metadataError(title, category, date, provider, notes);
        if (problem != null) {
            return formWithError(model, problem, title, category, documentDate, provider, notes);
        }
        String filename = sanitizeFilename(file.getOriginalFilename());
        String storageName = UUID.randomUUID() + "-" + filename;
        fileStore.save(storageName, file.getBytes());
        Document saved = documentRepository.save(new Document(me, title.trim(), category.trim(), filename,
                storageName, date, Instant.now(), provider.trim(), file.getSize(), file.getContentType(), notes.trim()));
        audit("DOCUMENT_UPLOADED", me, saved, "Uploaded by document owner.");
        flash.addFlashAttribute("notice", "Document uploaded.");
        return "redirect:/documents/" + saved.getId();
    }

    @GetMapping("/documents/{id}")
    public String show(@RequestAttribute("me") User me, @PathVariable Long id, Model model) {
        model.addAttribute("document", find(id, me));
        return "document";
    }

    @GetMapping("/documents/{id}/edit")
    public String editPage(@RequestAttribute("me") User me, @PathVariable Long id, Model model) {
        Document document = find(id, me);
        model.addAttribute("id", id);
        fill(model, document.getTitle(), document.getCategory(), document.getDocumentDate().toString(),
                document.getProvider(), document.getNotes());
        return "form";
    }

    @PostMapping("/documents/{id}/edit")
    public String edit(@RequestAttribute("me") User me, @PathVariable Long id,
                       @RequestParam String title, @RequestParam String category, @RequestParam String documentDate,
                       @RequestParam(defaultValue = "") String provider,
                       @RequestParam(defaultValue = "") String notes,
                       Model model, RedirectAttributes flash) {
        Document document = find(id, me);
        LocalDate date = parseDate(documentDate);
        String problem = metadataError(title, category, date, provider, notes);
        if (problem != null) {
            model.addAttribute("id", id);
            return formWithError(model, problem, title, category, documentDate, provider, notes);
        }
        document.updateMetadata(title.trim(), category.trim(), provider.trim(), date, notes.trim());
        documentRepository.save(document);
        flash.addFlashAttribute("notice", "Details saved.");
        return "redirect:/documents/" + id;
    }

    @Transactional
    @PostMapping("/documents/{id}/delete")
    public String delete(@RequestAttribute("me") User me, @PathVariable Long id, RedirectAttributes flash)
            throws IOException {
        Document document = find(id, me);
        fileStore.delete(document.getFilePath());
        shareRepository.deleteAllByDocumentId(id);
        auditLogRepository.clearDocumentReference(id);
        documentRepository.delete(document);
        audit("DOCUMENT_DELETED", me, null, "Owner deleted a document.");
        flash.addFlashAttribute("notice", "Document deleted.");
        return "redirect:/documents";
    }

    @GetMapping("/documents/{id}/download")
    public ResponseEntity<Resource> download(@RequestAttribute("me") User me, @PathVariable Long id) {
        return send(find(id, me), me, false);
    }

    @GetMapping("/documents/{id}/view")
    public ResponseEntity<Resource> view(@RequestAttribute("me") User me, @PathVariable Long id) {
        return send(find(id, me), me, true);
    }

    private ResponseEntity<Resource> send(Document document, User me, boolean inline) {
        byte[] data = Web.read(fileStore, document);
        if (data == null) throw Web.notFound("Document file not found.");
        audit("DOCUMENT_DOWNLOADED", me, document, "Downloaded by document owner.");
        return Web.file(document, data, inline);
    }

    private List<Document> owned(User me) {
        return documentRepository.findAllByOwnerIdOrderByDocumentDateDesc(me.getId());
    }

    private Document find(Long id, User me) {
        return documentRepository.findByIdAndOwnerId(id, me.getId())
                .orElseThrow(() -> Web.notFound("Document not found."));
    }

    private void audit(String action, User actor, Document document, String details) {
        auditLogRepository.save(new AuditLog(action, actor, document, Instant.now(), details));
    }

    private static long count(List<Document> documents, String category) {
        return documents.stream().filter(d -> d.getCategory().equals(category)).count();
    }

    // Shows the form again with what the user typed.
    private static String formWithError(Model model, String problem, String title, String category,
                                        String documentDate, String provider, String notes) {
        model.addAttribute("error", problem);
        fill(model, title, category, documentDate, provider, notes);
        return "form";
    }

    private static void fill(Model model, String title, String category, String documentDate,
                             String provider, String notes) {
        model.addAttribute("title", title);
        model.addAttribute("category", category);
        model.addAttribute("documentDate", documentDate);
        model.addAttribute("provider", provider);
        model.addAttribute("notes", notes);
    }

    private String metadataError(String title, String category, LocalDate date, String provider, String notes) {
        if (title.isBlank() || category.isBlank() || date == null) {
            return "Title, category, and a valid document date are required.";
        }
        if (date.isAfter(format.today())) return "The document date cannot be in the future.";
        if (title.trim().length() > 200 || category.trim().length() > 100 || provider.trim().length() > 200) {
            return "Title, category, or provider is too long.";
        }
        return notes.trim().length() > 500 ? "Notes can be up to 500 characters." : null;
    }

    // Checks the first bytes so a renamed file cannot be uploaded.
    private static boolean hasValidContent(MultipartFile file) throws IOException {
        byte[] signature = switch (String.valueOf(file.getContentType())) {
            case "application/pdf" -> new byte[]{'%', 'P', 'D', 'F', '-'};
            case "image/png" -> new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
            case "image/jpeg" -> new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff};
            default -> null;
        };
        if (signature == null) return false;
        try (InputStream input = file.getInputStream()) {
            return Arrays.equals(input.readNBytes(signature.length), signature);
        }
    }

    private static LocalDate parseDate(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    private static String sanitizeFilename(String filename) {
        String safe = Paths.get(filename == null ? "document" : filename).getFileName().toString()
                .replaceAll("[^a-zA-Z0-9._-]", "_");
        return safe.isBlank() ? "document" : safe;
    }
}
