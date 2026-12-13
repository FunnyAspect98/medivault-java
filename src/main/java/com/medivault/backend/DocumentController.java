package com.medivault.backend;

import com.medivault.backend.model.Doctor;
import com.medivault.backend.model.Document;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.DoctorRepository;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

// Dashboard, document list, upload, edit, delete and download.
@Controller
public class DocumentController {

    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024;

    private final DocumentRepository documentRepository;
    private final DoctorRepository doctorRepository;
    private final AuditTrail audit;
    private final Profiles profiles;
    private final DocumentShareRepository shareRepository;
    private final FileStorageService fileStorage;
    private final DisplayFormat format;

    public DocumentController(DocumentRepository documentRepository, DoctorRepository doctorRepository, AuditTrail audit, Profiles profiles,
                              DocumentShareRepository shareRepository, FileStorageService fileStorage, DisplayFormat format) {
        this.documentRepository = documentRepository;
        this.doctorRepository = doctorRepository;
        this.audit = audit;
        this.profiles = profiles;
        this.shareRepository = shareRepository;
        this.fileStorage = fileStorage;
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
                .sorted(Comparator.comparing(Document::getUpdatedAt).reversed()).limit(5).toList());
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
                .filter(d -> (d.getTitle() + " " + d.getNotes() + " " + d.getFilename())
                        .toLowerCase(Locale.ROOT).contains(term))
                .sorted(sort.equals("old") ? order : order.reversed()).toList());
        model.addAttribute("total", all.size());
        model.addAttribute("search", search);
        model.addAttribute("category", category);
        model.addAttribute("sort", sort);
        return "documents";
    }

    // The fields of the upload and edit form.
    public record Details(String title, String category, String documentDate, String notes,
                          String diagnosis, String medications, String labResults,
                          Long doctorId) {
        public Details {
            title = Objects.requireNonNullElse(title, "").trim();
            category = Objects.requireNonNullElse(category, "").trim();
            documentDate = Objects.requireNonNullElse(documentDate, "");
            notes = Objects.requireNonNullElse(notes, "").trim();
            diagnosis = Objects.requireNonNullElse(diagnosis, "").trim();
            medications = Objects.requireNonNullElse(medications, "").trim();
            labResults = Objects.requireNonNullElse(labResults, "").trim();
        }
    }

    // The choices for "Doctor who treated you" on the upload and edit form.
    @ModelAttribute("doctors")
    public List<Doctor> doctors() {
        return doctorRepository.search("");
    }

    private Doctor doctorFor(Details form) {
        return form.doctorId() == null ? null
                : doctorRepository.findById(form.doctorId()).orElseThrow(() -> WebUtils.notFound("Doctor not found."));
    }

    @GetMapping("/upload")
    public String uploadPage() {
        return "form";
    }

    @Transactional
    @PostMapping("/upload")
    public String upload(@RequestAttribute("me") User me, @RequestParam MultipartFile file,
                         @ModelAttribute("form") Details form, Model model, RedirectAttributes flash) throws IOException {
        String problem = file.isEmpty() || file.getSize() > MAX_FILE_SIZE || !hasValidContent(file)
                ? "Choose a PDF, JPG or PNG file up to 10 MB."
                : validate(form);
        if (problem != null) {
            model.addAttribute("error", problem);
            return "form";
        }
        String filename = sanitizeFilename(file.getOriginalFilename(), file.getContentType());
        String storageName = UUID.randomUUID() + "-" + filename;
        fileStorage.save(storageName, file.getBytes());
        Document record = new Document(profiles.patient(me), form.title(), form.category(), storageName,
                parseDate(form.documentDate()), form.notes());
        record.setDoctor(doctorFor(form));
        record.updateClinical(form.diagnosis(), form.medications(), form.labResults());
        Document saved = documentRepository.save(record);
        recordActivity("DOCUMENT_UPLOADED", me, saved.getId());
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
        model.addAttribute("form", new Details(document.getTitle(), document.getCategory(),
                document.getDocumentDate().toString(), document.getNotes(),
                document.getDiagnosis(), document.getMedications(), document.getLabResults(),
                document.getDoctor() == null ? null : document.getDoctor().getId()));
        return "form";
    }

    @PostMapping("/documents/{id}/edit")
    public String edit(@RequestAttribute("me") User me, @PathVariable Long id,
                       @ModelAttribute("form") Details form, Model model, RedirectAttributes flash) {
        Document document = find(id, me);
        String problem = validate(form);
        if (problem != null) {
            model.addAttribute("id", id);
            model.addAttribute("error", problem);
            return "form";
        }
        document.updateMetadata(form.title(), form.category(), parseDate(form.documentDate()), form.notes());
        document.setDoctor(doctorFor(form));
        document.updateClinical(form.diagnosis(), form.medications(), form.labResults());
        documentRepository.save(document);
        flash.addFlashAttribute("notice", "Details saved.");
        return "redirect:/documents/" + id;
    }

    @Transactional
    @PostMapping("/documents/{id}/delete")
    public String delete(@RequestAttribute("me") User me, @PathVariable Long id, RedirectAttributes flash) {
        Document document = find(id, me);
        fileStorage.delete(document.getStoredName());
        shareRepository.deleteAllByDocumentId(id);
        documentRepository.delete(document);
        recordActivity("DOCUMENT_DELETED", me, id);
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
        byte[] data = fileStorage.read(document.getStoredName());
        if (data == null) {
            throw WebUtils.notFound("Document file not found.");
        }
        recordActivity("DOCUMENT_DOWNLOADED", me, document.getId());
        return WebUtils.file(document, data, inline);
    }

    private List<Document> owned(User me) {
        return documentRepository.findAllByPatientUserIdOrderByCreatedAtDesc(me.getId());
    }

    private Document find(Long id, User me) {
        return documentRepository.findByIdAndPatientUserId(id, me.getId())
                .orElseThrow(() -> WebUtils.notFound("Document not found."));
    }

    private void recordActivity(String action, User user, Long recordId) {
        audit.record(user, action, "healthrecords", recordId, null);
    }

    private static long count(List<Document> documents, String category) {
        return documents.stream().filter(d -> d.getCategory().equals(category)).count();
    }

    // Gives the first problem with the form, or null if it is fine.
    private String validate(Details form) {
        LocalDate date = parseDate(form.documentDate());
        if (form.title().isEmpty() || form.category().isEmpty() || date == null) {
            return "Title, category, and a valid document date are required.";
        }
        if (date.isAfter(format.today())) {
            return "The document date cannot be in the future.";
        }
        if (form.title().length() > 200 || form.category().length() > 100) {
            return "Title or category is too long.";
        }
        if (Math.max(form.diagnosis().length(), Math.max(form.medications().length(), form.labResults().length())) > 1000) {
            return "Diagnosis, medications and lab results can be up to 1000 characters each.";
        }
        return form.notes().length() > 500 ? "Notes can be up to 500 characters." : null;
    }

    // Checks the first bytes so a renamed file cannot be uploaded.
    private static boolean hasValidContent(MultipartFile file) throws IOException {
        byte[] signature = switch (String.valueOf(file.getContentType())) {
            case "application/pdf" -> new byte[]{'%', 'P', 'D', 'F', '-'};
            case "image/png" -> new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
            case "image/jpeg" -> new byte[]{(byte) 0xff, (byte) 0xd8, (byte) 0xff};
            default -> null;
        };
        if (signature == null) {
            return false;
        }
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

    // Keeps the name safe and short, with an ending that matches the file's real type.
    private static String sanitizeFilename(String filename, String type) {
        String safe = Paths.get(filename == null ? "document" : filename).getFileName().toString()
                .replaceAll("[^a-zA-Z0-9._-]", "_");
        String ending = type.equals("application/pdf") ? ".pdf" : type.equals("image/png") ? ".png" : ".jpg";
        String stem = safe.replaceAll("(?i)\\.(pdf|png|jpe?g)$", "");
        return (stem.length() > 100 ? stem.substring(0, 100) : stem) + ending;
    }
}
