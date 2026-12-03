package com.medivault.backend;

import com.medivault.backend.model.Document;
import com.medivault.backend.model.DocumentShare;
import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.AuditLogRepository;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.time.LocalDate;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

@ExtendWith(MockitoExtension.class)
class SharingControllerTest {

    @Mock private DocumentShareRepository shareRepository;
    @Mock private DocumentRepository documentRepository;
    @Mock private UserRepository userRepository;
    @Mock private AuditLogRepository auditLogRepository;
    private MockMvc mockMvc;
    @TempDir
    Path storage;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                new SharingController(shareRepository, documentRepository, userRepository, auditLogRepository, storage)).build();
    }

    @Test
    void sharingRequiresAuthenticatedPatient() throws Exception {
        mockMvc.perform(post("/api/shares")
                        .param("documentId", "1")
                        .param("recipientEmail", "doctor@example.com"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void sharingRejectsNonDoctorRecipient() throws Exception {
        User patient = new User("Patient", "patient@example.com", "hash");
        User recipient = new User("Other patient", "other@example.com", "hash", UserRole.PATIENT);
        Document document = new Document(patient, "Report", "Lab", "report.pdf", "stored-report.pdf",
                LocalDate.now(), Instant.now(), "", 10, "application/pdf", "");
        when(documentRepository.findByIdAndOwnerId(1L, 1L)).thenReturn(Optional.of(document));
        when(userRepository.findByEmailIgnoreCase("other@example.com")).thenReturn(Optional.of(recipient));

        mockMvc.perform(post("/api/shares")
                        .sessionAttr("userId", 1L)
                        .param("documentId", "1")
                        .param("recipientEmail", "other@example.com"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(shareRepository, auditLogRepository);
    }

    @Test
    void sharingCreatesConsentForDoctor() throws Exception {
        User patient = new User("Patient", "patient@example.com", "hash");
        User doctor = new User("Doctor", "doctor@example.com", "hash", UserRole.DOCTOR);
        Document document = new Document(patient, "Report", "Lab", "report.pdf", "stored-report.pdf",
                LocalDate.now(), Instant.now(), "", 10, "application/pdf", "");
        when(documentRepository.findByIdAndOwnerId(1L, 1L)).thenReturn(Optional.of(document));
        when(userRepository.findByEmailIgnoreCase("doctor@example.com")).thenReturn(Optional.of(doctor));
        when(shareRepository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/shares")
                        .sessionAttr("userId", 1L)
                        .param("documentId", "1")
                        .param("recipientEmail", "doctor@example.com"))
                .andExpect(status().isCreated());
        verify(shareRepository).save(any());
        verify(auditLogRepository).save(any());
    }

    @Test
    void sharingPersistsTheFetchedDocumentOwnerForConsentAndAudit() throws Exception {
        User patient = new User("Patient", "patient@example.com", "hash");
        User doctor = new User("Doctor", "doctor@example.com", "hash", UserRole.DOCTOR);
        Document document = new Document(patient, "Report", "Lab", "report.pdf", "stored-report.pdf",
                LocalDate.now(), Instant.now(), "", 10, "application/pdf", "");
        when(documentRepository.findByIdAndOwnerId(1L, 1L)).thenReturn(Optional.of(document));
        when(userRepository.findByEmailIgnoreCase("doctor@example.com")).thenReturn(Optional.of(doctor));
        when(shareRepository.save(any(DocumentShare.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/shares")
                        .sessionAttr("userId", 1L)
                        .param("documentId", "1")
                        .param("recipientEmail", "doctor@example.com"))
                .andExpect(status().isCreated());

        verify(shareRepository).save(argThat(saved ->
                saved.getPatient() == patient && saved.getDocument() == document && saved.getRecipient() == doctor));
        verify(auditLogRepository).save(any());
    }

    @Test
    void sharingRejectsUnknownDocumentId() throws Exception {
        when(documentRepository.findByIdAndOwnerId(99L, 1L)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/shares")
                        .sessionAttr("userId", 1L)
                        .param("documentId", "99")
                        .param("recipientEmail", "doctor@example.com"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Document not found or it does not belong to you."));

        verifyNoInteractions(shareRepository, auditLogRepository);
    }

    @Test
    void sharingRejectsDocumentOwnedByAnotherPatient() throws Exception {
        when(documentRepository.findByIdAndOwnerId(1L, 1L)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/shares")
                        .sessionAttr("userId", 1L)
                        .param("documentId", "1")
                        .param("recipientEmail", "doctor@example.com"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Document not found or it does not belong to you."));
    }

    @Test
    void sharingRejectsUnknownRecipientEmail() throws Exception {
        User patient = new User("Patient", "patient@example.com", "hash");
        Document document = new Document(patient, "Report", "Lab", "report.pdf", "stored-report.pdf",
                LocalDate.now(), Instant.now(), "", 10, "application/pdf", "");
        when(documentRepository.findByIdAndOwnerId(1L, 1L)).thenReturn(Optional.of(document));
        when(userRepository.findByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/shares")
                        .sessionAttr("userId", 1L)
                        .param("documentId", "1")
                        .param("recipientEmail", "missing@example.com"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No user exists with that recipient email."));

        verifyNoInteractions(shareRepository, auditLogRepository);
    }

    @Test
    void incomingSharesReturnsEmptyListWhenDoctorHasNoShares() throws Exception {
        when(shareRepository.findAllByRecipientIdOrderByConsentedAtDesc(2L)).thenReturn(List.of());

        mockMvc.perform(get("/api/shares/incoming").sessionAttr("userId", 2L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void incomingSharesReturnsActiveShareForRecipient() throws Exception {
        User patient = new User("Patient", "patient@example.com", "hash");
        User doctor = new User("Doctor", "doctor@example.com", "hash", UserRole.DOCTOR);
        Document document = new Document(patient, "Blood report", "Lab Reports", "report.pdf",
                "stored-report.pdf", LocalDate.now(), Instant.now(), "", 10, "application/pdf", "");
        DocumentShare share = new DocumentShare(document, patient, doctor, Instant.now(), null);
        when(shareRepository.findAllByRecipientIdOrderByConsentedAtDesc(2L)).thenReturn(List.of(share));

        mockMvc.perform(get("/api/shares/incoming").sessionAttr("userId", 2L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Blood report"))
                .andExpect(jsonPath("$[0].filename").value("report.pdf"))
                .andExpect(jsonPath("$[0].patientEmail").value("patient@example.com"))
                .andExpect(jsonPath("$[0].recipientEmail").value("doctor@example.com"));
    }

    @Test
    void authorizedRecipientDownloadsTheStoredSharedFile() throws Exception {
        User patient = mock(User.class);
        User doctor = userWithId(2L, "doctor@example.com");
        Document document = new Document(patient, "Blood Report", "Lab", "blood-report.pdf",
                "stored-blood-report.pdf", LocalDate.now(), Instant.now(), "", 12, "application/pdf", "");
        DocumentShare share = new DocumentShare(document, patient, doctor, Instant.now(), null);
        Files.writeString(storage.resolve("stored-blood-report.pdf"), "blood report bytes");
        when(shareRepository.findById(1L)).thenReturn(Optional.of(share));

        mockMvc.perform(get("/api/shares/1/download").sessionAttr("userId", 2L))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(content().string("blood report bytes"));
        verify(auditLogRepository).save(any());
    }

    @Test
    void missingSharedFileReturnsNotFound() throws Exception {
        User patient = mock(User.class);
        User doctor = userWithId(2L, "doctor@example.com");
        Document document = new Document(patient, "Blood Report", "Lab", "blood-report.pdf",
                "missing-blood-report.pdf", LocalDate.now(), Instant.now(), "", 12, "application/pdf", "");
        when(shareRepository.findById(1L)).thenReturn(Optional.of(
                new DocumentShare(document, patient, doctor, Instant.now(), null)));

        mockMvc.perform(get("/api/shares/1/download").sessionAttr("userId", 2L))
                .andExpect(status().isNotFound());
        verifyNoInteractions(auditLogRepository);
    }

    @Test
    void unauthorizedRecipientCannotDownloadSharedFile() throws Exception {
        User patient = mock(User.class);
        User doctor = userWithId(2L, "doctor@example.com");
        Document document = new Document(patient, "Blood Report", "Lab", "blood-report.pdf",
                "stored-blood-report.pdf", LocalDate.now(), Instant.now(), "", 12, "application/pdf", "");
        when(shareRepository.findById(1L)).thenReturn(Optional.of(
                new DocumentShare(document, patient, doctor, Instant.now(), null)));

        mockMvc.perform(get("/api/shares/1/download").sessionAttr("userId", 3L))
                .andExpect(status().isNotFound());
        verifyNoInteractions(auditLogRepository);
    }

    private static User userWithId(Long id, String email) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(id);
        return user;
    }
}
