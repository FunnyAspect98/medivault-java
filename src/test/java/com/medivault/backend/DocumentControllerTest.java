package com.medivault.backend;

import com.medivault.backend.model.Document;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Path;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("null")
class DocumentControllerTest {

    @Mock
    private DocumentRepository documentRepository;

    @Mock
    private UserRepository userRepository;

    private MockMvc mockMvc;
    private Path storage;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        storage = tempDir.resolve("files");
        mockMvc = MockMvcBuilders.standaloneSetup(
                new DocumentController(documentRepository, userRepository, storage)).build();
    }

    @AfterEach
    void cleanUp() {
        // The temporary directory is cleaned by JUnit.
    }

    @Test
    void documentListRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/documents"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void uploadStoresFileAndMetadataForAuthenticatedUser() throws Exception {
        User owner = new User("Alex", "alex@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(documentRepository.save(any(Document.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MockMultipartFile file = new MockMultipartFile(
                "file", "../../report.pdf", MediaType.APPLICATION_PDF_VALUE, "%PDF-1.4 medical data".getBytes());

        mockMvc.perform(multipart("/api/documents")
                        .file(file)
                        .param("title", "Blood report")
                        .param("category", "Lab Reports")
                        .param("documentDate", "2026-10-17")
                        .session(session()))
                .andExpect(status().isCreated());

        org.assertj.core.api.Assertions.assertThat(storage.toFile().listFiles()).hasSize(1);
    }

    @Test
    void uploadAcceptsA138MegabytePdfForAuthenticatedUser() throws Exception {
        User owner = new User("Alex", "alex@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(owner));
        when(documentRepository.save(any(Document.class))).thenAnswer(invocation -> invocation.getArgument(0));

        MockMultipartFile file = new MockMultipartFile(
                "file", "report.pdf", MediaType.APPLICATION_PDF_VALUE,
                java.util.Arrays.copyOf("%PDF-1.4".getBytes(), 1_380 * 1024));

        mockMvc.perform(multipart("/api/documents")
                        .file(file)
                        .param("title", "Blood report")
                        .param("category", "Lab Reports")
                        .param("documentDate", "2026-10-17")
                        .session(session()))
                .andExpect(status().isCreated());
    }

    @Test
    void uploadRejectsFilesOverTenMegabytesWithClearMessage() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "report.pdf", MediaType.APPLICATION_PDF_VALUE, new byte[10 * 1024 * 1024 + 1]);

        mockMvc.perform(multipart("/api/documents")
                        .file(file)
                        .param("title", "Blood report")
                        .param("category", "Lab Reports")
                        .param("documentDate", "2026-10-17")
                        .session(session()))
                .andExpect(status().isBadRequest())
                .andExpect(content().json("{\"message\":\"Choose a non-empty PDF, JPG, or PNG file up to 10 MB.\"}"));
    }

    @Test
    void uploadRequiresAuthentication() throws Exception {
        MockMultipartFile file = new MockMultipartFile(
                "file", "report.pdf", MediaType.APPLICATION_PDF_VALUE, "%PDF-1.4 medical data".getBytes());

        mockMvc.perform(multipart("/api/documents")
                        .file(file)
                        .param("title", "Blood report")
                        .param("category", "Lab Reports")
                        .param("documentDate", "2026-10-17"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ownershipIsCheckedBeforeDownloadAndDelete() throws Exception {
        when(documentRepository.findByIdAndOwnerId(42L, 1L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/documents/42/download").session(session()))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/api/documents/42").session(session()))
                .andExpect(status().isNotFound());
    }

    @Test
    void downloadReturnsTheRequestedDocumentBytes() throws Exception {
        User owner = new User("Alex", "alex@example.com", "hash");
        Document document = new Document(owner, "Blood report", "Lab Reports", "blood-report.pdf",
                "stored-report.pdf", LocalDate.parse("2026-10-17"), Instant.now(), "", 12,
                MediaType.APPLICATION_PDF_VALUE, "");
        Files.createDirectories(storage);
        Files.writeString(storage.resolve("stored-report.pdf"), "this report belongs to this document");
        when(documentRepository.findByIdAndOwnerId(7L, 1L)).thenReturn(Optional.of(document));

        mockMvc.perform(get("/api/documents/7/download").session(session()))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(content().bytes("this report belongs to this document".getBytes()));
    }

    @Test
    void listReturnsOnlyRepositoryResultsForAuthenticatedUser() throws Exception {
        when(documentRepository.findAllByOwnerIdOrderByDocumentDateDesc(1L)).thenReturn(List.of());

        mockMvc.perform(get("/api/documents").session(session()))
                .andExpect(status().isOk());

        verify(documentRepository).findAllByOwnerIdOrderByDocumentDateDesc(1L);
    }

    @Test
    void deleteRemovesMetadataEvenWhenStoredFileIsAlreadyMissing() throws Exception {
        User owner = new User("Alex", "alex@example.com", "hash");
        Document document = new Document(owner, "Missing file", "Lab Reports", "missing.pdf",
                "missing.pdf", LocalDate.now(), Instant.now(), "", 12,
                MediaType.APPLICATION_PDF_VALUE, "");
        when(documentRepository.findByIdAndOwnerId(2L, 1L)).thenReturn(Optional.of(document));

        mockMvc.perform(delete("/api/documents/2").session(session()))
                .andExpect(status().isNoContent());

        verify(documentRepository).delete(document);
    }

    private org.springframework.mock.web.MockHttpSession session() {
        org.springframework.mock.web.MockHttpSession session = new org.springframework.mock.web.MockHttpSession();
        session.setAttribute("userId", 1L);
        return session;
    }
}
