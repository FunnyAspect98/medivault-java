package com.medivault.backend;

import com.medivault.backend.repository.AuditLogRepository;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;

// Uses the website the way a browser does: pages and form posts.
@SpringBootTest
@AutoConfigureMockMvc
class WebsiteTest {

    private static final byte[] PDF = "%PDF-1.4 test".getBytes();

    @Autowired private MockMvc mvc;
    @Autowired private org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired private AccountInitializer setup;
    @Autowired private UserRepository users;
    @Autowired private DocumentRepository documents;
    @Autowired private DocumentShareRepository shares;
    @Autowired private FileStorageService files;
    @Autowired private AuditLogRepository logs;

    @Test
    void pagesNeedSignInAndUseNoScripts() throws Exception {
        for (String path : new String[]{"/", "/documents", "/upload", "/shared", "/activity", "/profile", "/users"}) {
            mvc.perform(get(path)).andExpect(redirectedUrl("/login"));
        }
        for (String path : new String[]{"/login", "/register"}) {
            mvc.perform(get(path)).andExpect(status().isOk())
                    .andExpect(header().string("Content-Security-Policy", containsString("script-src 'none'")))
                    .andExpect(content().string(not(containsString("<script"))));
        }
        mvc.perform(get("/styles.css")).andExpect(status().isOk());
        mvc.perform(get("/api/health")).andExpect(content().string("MediVault backend is running"));

        MockHttpSession someone = register("Every Page", "pages@example.test");
        for (String path : new String[]{"/", "/documents", "/upload", "/access", "/activity", "/profile"}) {
            page(someone, path).andExpect(status().isOk()).andExpect(content().string(not(containsString("<script"))));
        }
        page(someone, "/users").andExpect(status().isForbidden());
        mvc.perform(post("/logout").session(someone)).andExpect(redirectedUrl("/login"));
        assertEquals(true, someone.isInvalid());
    }

    @Test
    void accountsAndPasswords() throws Exception {
        MockHttpSession user = register("Ann", "ann@example.test");
        mvc.perform(post("/register").param("name", "Ann").param("email", "ann@example.test")
                        .param("password", "password-123").param("confirm", "password-123"))
                .andExpect(content().string(containsString("already exists")));
        mvc.perform(post("/register").param("name", "Bo").param("email", "bo@example.test")
                        .param("password", "password-123").param("confirm", "different-123"))
                .andExpect(content().string(containsString("Passwords do not match.")));

        changePassword(user, "wrong-password", "new-password-1")
                .andExpect(flash().attribute("error", "The current password is not correct."));
        changePassword(user, "password-123", "new-password-1")
                .andExpect(flash().attribute("notice", "Password changed."));
        signIn("ann@example.test", "new-password-1").andExpect(redirectedUrl("/"));

        for (int i = 0; i < LoginLimiter.MAX_FAILURES; i++) signIn("ann@example.test", "wrong-password");
        signIn("ann@example.test", "new-password-1").andExpect(content().string(containsString("Too many failed")));
    }

    @Test
    void documentsCanBeAddedFoundChangedAndRemoved() throws Exception {
        MockHttpSession owner = register("Owner", "owner@example.test");
        MockHttpSession other = register("Other", "other@example.test");

        upload(owner, "fake.pdf", "not a pdf".getBytes(), "Fake", "2026-01-15")
                .andExpect(content().string(containsString("Choose a PDF, JPG or PNG file")));
        upload(owner, "later.pdf", PDF, "Later", "2999-01-01")
                .andExpect(content().string(containsString("cannot be in the future")));

        byte[] large = new byte[3 * 1024 * 1024];
        System.arraycopy(PDF, 0, large, 0, PDF.length);
        upload(owner, "blood test.pdf", large, "Blood report", "2026-01-15").andExpect(status().is3xxRedirection());
        long id = latestDocument();
        String stored = documents.findById(id).orElseThrow().getStoredName();
        assertEquals(large.length, files.size(stored));

        page(owner, "/documents/" + id).andExpect(content().string(containsString("Blood report")));
        page(owner, "/documents/" + id + "/download").andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(content().bytes(large));
        page(owner, "/documents/" + id + "/view")
                .andExpect(header().string("Content-Disposition", containsString("inline")))
                .andExpect(header().string("Content-Security-Policy", "frame-ancestors 'self'"));
        page(owner, "/documents?search=blood").andExpect(content().string(containsString("Showing 1 of 1")))
                .andExpect(content().string(containsString("href=\"/documents/" + id + "#share\"")));
        page(owner, "/documents?category=Prescriptions").andExpect(content().string(containsString("No documents match")));

        page(other, "/documents/" + id).andExpect(status().isNotFound());
        page(other, "/documents/" + id + "/download").andExpect(status().isNotFound());
        mvc.perform(post("/documents/" + id + "/delete").session(other)).andExpect(status().isNotFound());

        page(owner, "/documents/" + id + "/edit").andExpect(content().string(containsString("Blood report")));
        mvc.perform(post("/documents/" + id + "/edit").session(owner).param("title", "Renamed")
                        .param("category", "Lab Reports").param("documentDate", "2026-01-16").param("notes", "fasting"))
                .andExpect(flash().attribute("notice", "Details saved."));
        page(owner, "/documents?search=fasting").andExpect(content().string(containsString("Renamed")));
        page(owner, "/").andExpect(content().string(containsString("Renamed")));

        mvc.perform(post("/documents/" + id + "/delete").session(owner)).andExpect(redirectedUrl("/documents"));
        assertNull(files.read(stored));
        page(owner, "/documents/" + id).andExpect(status().isNotFound());
    }

    @Test
    void doctorCanViewASharedImage() throws Exception {
        MockHttpSession patient = register("Img", "img@example.test");
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 1, 2, 3};
        mvc.perform(multipart("/upload").file(new MockMultipartFile("file", "scan.png", "image/png", png))
                .param("title", "Scan").param("category", "Lab Reports").param("documentDate", "2026-01-15")
                .session(patient)).andExpect(status().is3xxRedirection());
        share(patient, latestDocument(), "doctor@demo.test", "");
        long shareId = shares.findAll().stream().mapToLong(s -> s.getId()).max().orElseThrow();

        MockHttpSession doctor = doctorSignIn("doctor@demo.test", "test-only-demo-password");
        page(doctor, "/shares/" + shareId).andExpect(content().string(containsString("<img src=\"/shares/" + shareId + "/view")));
        page(doctor, "/shares/" + shareId + "/view").andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(png));
    }

    @Test
    void patientDetailsAreSavedInTheDatabase() throws Exception {
        MockHttpSession patient = register("Details", "details@example.test");
        mvc.perform(post("/profile/details").session(patient).param("phone", "98765 43210")
                        .param("dateOfBirth", "2005-04-12").param("gender", "Male").param("bloodGroup", "O+")
                        .param("address", "Sion, Mumbai").param("emergencyContactName", "Asha")
                        .param("emergencyContactPhone", "91234 56789").param("emergencyContactRelation", "Mother")
                        .param("allergies", "Penicillin").param("medicalHistory", ""))
                .andExpect(flash().attribute("notice", "Details saved."));
        var row = jdbc.queryForMap("SELECT p.*, u.phone FROM patients p JOIN users u ON u.user_id = p.user_id "
                + "WHERE u.email = 'details@example.test'");
        assertEquals("2005-04-12", row.get("date_of_birth").toString());
        assertEquals("O+", row.get("blood_group"));
        assertEquals("Mother", row.get("emergency_contact_relation"));
        assertEquals("Penicillin", row.get("allergies"));
        assertEquals("98765 43210", row.get("phone"));
        assertEquals(null, row.get("medical_history")); // left blank
        page(patient, "/profile").andExpect(content().string(containsString("Penicillin")));
    }

    @Test
    void demoAccountsCanSignIn() throws Exception {
        var patient = users.findByEmailIgnoreCase("patient@demo.test").orElseThrow();
        patient.setPasswordHash("changed");
        users.save(patient);
        setup.run(null); // a restart puts the demo password back
        signIn("patient@demo.test", "test-only-demo-password").andExpect(redirectedUrl("/"));
        doctorSignIn("doctor@demo.test", "test-only-demo-password");
    }

    @Test
    void sharingWithDoctorsAndAdminApproval() throws Exception {
        MockHttpSession patient = register("Pat", "pat@example.test");
        MockHttpSession doctor = register("Doc", "doc@example.test");
        MockHttpSession admin = (MockHttpSession) signIn("admin@example.test", "test-only-admin-password")
                .andReturn().getRequest().getSession(false);
        upload(patient, "report.pdf", PDF, "Scan", "2026-01-15");
        long id = latestDocument();

        share(patient, id, "doc@example.test", "")
                .andExpect(flash().attribute("error", "That is not a doctor's account. Records can only be shared with doctors."));
        long doctorId = users.findByEmailIgnoreCase("doc@example.test").orElseThrow().getId();
        role(patient, doctorId, "DOCTOR").andExpect(status().isForbidden());
        role(admin, doctorId, "DOCTOR").andExpect(flash().attribute("notice", "Role updated."));
        page(admin, "/users").andExpect(content().string(containsString("doc@example.test")));

        share(patient, id, "nobody@example.test", "").andExpect(flash().attribute("error", "No user exists with that email."));
        share(patient, id, "doc@example.test", "2000-01-01T10:00")
                .andExpect(flash().attribute("error", "Choose a future date and time."));
        share(patient, id, "doc@example.test", "2999-01-01T10:00");
        share(patient, id, "doc@example.test", ""); // sharing twice must still leave a single active share
        assertEquals(1, shares.findAll().stream().filter(s -> s.isActive(Instant.now())).count());
        long shareId = shares.findAll().stream().filter(s -> s.isActive(Instant.now())).findFirst().orElseThrow().getId();

        page(patient, "/access").andExpect(content().string(containsString("to doc@example.test")));
        page(doctor, "/doctor/records").andExpect(content().string(containsString("Pat")));
        page(doctor, "/shares/" + shareId).andExpect(status().isOk());
        page(doctor, "/shares/" + shareId + "/view").andExpect(content().bytes(PDF));
        page(patient, "/shares/" + shareId + "/download").andExpect(status().isNotFound());
        page(patient, "/activity").andExpect(content().string(containsString("Shared file opened")))
                .andExpect(content().string(containsString("· Scan")));
        assertTrue(logs.findAll().stream().allMatch(log -> log.getIpAddress() != null));

        mvc.perform(post("/shares/" + shareId + "/revoke").session(patient))
                .andExpect(flash().attribute("notice", "Access revoked."));
        page(doctor, "/shares/" + shareId + "/download").andExpect(status().isNotFound());

        share(patient, id, "doc@example.test", "");
        role(admin, doctorId, "PATIENT");
        assertEquals(0, shares.findAllByDoctorUserIdOrderByGrantedAtDesc(doctorId).stream().filter(s -> s.isActive(Instant.now())).count());
    }

    private MockHttpSession register(String name, String email) throws Exception {
        return (MockHttpSession) mvc.perform(post("/register").param("name", name).param("email", email)
                        .param("password", "password-123").param("confirm", "password-123"))
                .andExpect(redirectedUrl("/")).andReturn().getRequest().getSession(false);
    }

    private ResultActions signIn(String email, String password) throws Exception {
        return mvc.perform(post("/login").param("email", email).param("password", password));
    }

    private MockHttpSession doctorSignIn(String email, String password) throws Exception {
        return (MockHttpSession) mvc.perform(post("/doctor/login").param("email", email).param("password", password))
                .andExpect(redirectedUrl("/doctor")).andReturn().getRequest().getSession(false);
    }

    private ResultActions page(MockHttpSession session, String path) throws Exception {
        return mvc.perform(get(path).session(session));
    }

    private ResultActions changePassword(MockHttpSession session, String current, String next) throws Exception {
        return mvc.perform(post("/profile/password").session(session)
                .param("currentPassword", current).param("newPassword", next).param("confirm", next));
    }

    private ResultActions upload(MockHttpSession session, String filename, byte[] data, String title, String date)
            throws Exception {
        return mvc.perform(multipart("/upload")
                .file(new MockMultipartFile("file", filename, "application/pdf", data))
                .param("title", title).param("category", "Lab Reports").param("documentDate", date).session(session));
    }

    private long latestDocument() {
        return documents.findAll().stream().mapToLong(d -> d.getId()).max().orElseThrow();
    }

    private ResultActions share(MockHttpSession session, long documentId, String email, String expires) throws Exception {
        return mvc.perform(post("/documents/" + documentId + "/share").session(session)
                .param("email", email).param("expires", expires));
    }

    private ResultActions role(MockHttpSession session, long userId, String role) throws Exception {
        return mvc.perform(post("/users/" + userId + "/role").session(session).param("role", role));
    }
}
