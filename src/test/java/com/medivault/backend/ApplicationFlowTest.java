package com.medivault.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Runs the real application against a real SQL database, from registration to revoked access. */
@SpringBootTest
@AutoConfigureMockMvc
class ApplicationFlowTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private com.medivault.backend.repository.FileChunkRepository chunks;

    @Test
    void patientSharesWithDoctorThenRevokes() throws Exception {
        MockHttpSession patient = register("Pat", "pat@example.test");
        MockHttpSession doctor = register("Doc", "doc@example.test");
        MockHttpSession admin = login("admin@example.test", "test-only-admin-password");

        mvc.perform(get("/api/admin/users").session(patient)).andExpect(status().isForbidden());
        long doctorId = read(doctor, "/api/auth/me", "id");
        changeRole(admin, doctorId, "DOCTOR");

        long documentId = json.readTree(mvc.perform(multipart("/api/documents")
                        .file(new MockMultipartFile("file", "report.pdf", "application/pdf", "%PDF-1.4 x".getBytes()))
                        .param("title", "Blood report").param("category", "Lab Reports")
                        .param("documentDate", "2026-01-15").session(patient))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();

        share(patient, documentId);
        share(patient, documentId); // sharing twice must still leave a single active consent
        String shares = mvc.perform(get("/api/shares/outgoing").session(patient))
                .andExpect(jsonPath("$.length()").value(1)).andReturn().getResponse().getContentAsString();
        long shareId = json.readTree(shares).get(0).get("id").asLong();

        mvc.perform(get("/api/shares/" + shareId + "/download").session(doctor)).andExpect(status().isOk());
        mvc.perform(get("/api/fhir/DocumentReference/" + documentId).session(doctor)).andExpect(status().isOk());
        mvc.perform(get("/api/activity").session(patient))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].action").value("SHARE_DOWNLOADED"))
                .andExpect(jsonPath("$[0].actorName").value("Doc"));

        mvc.perform(delete("/api/shares/" + shareId).session(patient)).andExpect(status().isNoContent());
        mvc.perform(get("/api/shares/outgoing").session(patient)).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/shares/" + shareId + "/download").session(doctor)).andExpect(status().isNotFound());
        mvc.perform(get("/api/fhir/Binary/" + documentId).session(doctor)).andExpect(status().isNotFound());

        share(patient, documentId);
        changeRole(admin, doctorId, "PATIENT");
        mvc.perform(get("/api/shares/incoming").session(doctor)).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(delete("/api/documents/" + documentId).session(patient)).andExpect(status().isNoContent());
    }

    @Test
    void largeFileIsStoredInTheDatabaseAndRemovedWithTheDocument() throws Exception {
        MockHttpSession session = register("Big", "big@example.test");
        byte[] data = new byte[5 * DatabaseFileStore.CHUNK_SIZE + 123];
        new java.util.Random(1).nextBytes(data);
        System.arraycopy("%PDF-".getBytes(), 0, data, 0, 5);
        long before = chunks.count();

        long id = json.readTree(mvc.perform(multipart("/api/documents")
                        .file(new MockMultipartFile("file", "big.pdf", "application/pdf", data))
                        .param("title", "Big scan").param("category", "Lab Reports")
                        .param("documentDate", "2026-01-15").session(session))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();

        org.assertj.core.api.Assertions.assertThat(chunks.count() - before).isEqualTo(6);
        mvc.perform(get("/api/documents/" + id + "/download").session(session))
                .andExpect(status().isOk()).andExpect(content().bytes(data));
        mvc.perform(delete("/api/documents/" + id).session(session)).andExpect(status().isNoContent());
        org.assertj.core.api.Assertions.assertThat(chunks.count()).isEqualTo(before);
    }

    @Test
    void fakeFileIsRejected() throws Exception {
        MockHttpSession session = register("Fake", "fake@example.test");
        mvc.perform(multipart("/api/documents")
                        .file(new MockMultipartFile("file", "x.pdf", "application/pdf", "<html>".getBytes()))
                        .param("title", "x").param("category", "Lab Reports")
                        .param("documentDate", "2026-01-15").session(session))
                .andExpect(status().isBadRequest());
    }

    @Test
    void repeatedWrongPasswordsAreBlocked() throws Exception {
        register("Lock", "lock@example.test");
        for (int i = 0; i < LoginAttemptLimiter.MAX_FAILURES; i++) {
            attempt("lock@example.test", "wrong-password").andExpect(status().isUnauthorized());
        }
        attempt("lock@example.test", "test-only-password").andExpect(status().isTooManyRequests());
    }

    @Test
    void passwordCanBeChanged() throws Exception {
        MockHttpSession session = register("Change", "change@example.test");
        mvc.perform(post("/api/auth/password").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"test-only-password\",\"newPassword\":\"another-test-password\"}"))
                .andExpect(status().isNoContent());
        attempt("change@example.test", "another-test-password").andExpect(status().isOk());
    }

    @Test
    void frontendIsServedWithSecurityHeaders() throws Exception {
        mvc.perform(get("/index.html")).andExpect(status().isOk())
                .andExpect(header().exists("Content-Security-Policy"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    private MockHttpSession register(String name, String email) throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/api/auth/register").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\",\"email\":\"%s\",\"password\":\"test-only-password\"}"
                                .formatted(name, email)))
                .andExpect(status().isCreated());
        return session;
    }

    private org.springframework.test.web.servlet.ResultActions attempt(String email, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private MockHttpSession login(String email, String password) throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(post("/api/auth/login").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
                .andExpect(status().isOk());
        return session;
    }

    private long read(MockHttpSession session, String url, String field) throws Exception {
        return json.readTree(mvc.perform(get(url).session(session)).andReturn().getResponse().getContentAsString())
                .get(field).asLong();
    }

    private void changeRole(MockHttpSession admin, long userId, String role) throws Exception {
        mvc.perform(patch("/api/admin/users/" + userId + "/role").session(admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"" + role + "\"}"))
                .andExpect(status().isOk());
    }

    private void share(MockHttpSession patient, long documentId) throws Exception {
        mvc.perform(post("/api/shares").session(patient).param("documentId", String.valueOf(documentId))
                        .param("recipientEmail", "doc@example.test"))
                .andExpect(status().isCreated());
    }
}
