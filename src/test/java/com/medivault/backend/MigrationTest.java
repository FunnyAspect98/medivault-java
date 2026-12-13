package com.medivault.backend;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Starts the app on a database in the old design and checks that nothing is lost.
@SpringBootTest
@AutoConfigureMockMvc
class MigrationTest {

    private static final String URL = "jdbc:h2:mem:old;MODE=MySQL;DB_CLOSE_DELAY=-1";
    private static final String STORED = "11111111-2222-3333-4444-555555555555-report.pdf";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DatabaseSetup setup;

    // Builds the old tables and some rows before the app starts.
    @DynamicPropertySource
    static void oldDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> URL);
        JdbcTemplate old = new JdbcTemplate(new DriverManagerDataSource(URL, "sa", ""));
        old.execute("CREATE TABLE users (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(255) NOT NULL, "
                + "email VARCHAR(255) NOT NULL UNIQUE, password_hash VARCHAR(255) NOT NULL, role VARCHAR(20))");
        old.execute("CREATE TABLE documents (id BIGINT AUTO_INCREMENT PRIMARY KEY, owner_id BIGINT NOT NULL, "
                + "title VARCHAR(255), category VARCHAR(255), filename VARCHAR(255), file_path VARCHAR(255), "
                + "document_date DATE, upload_timestamp DATETIME(6), provider VARCHAR(255), file_size BIGINT, "
                + "content_type VARCHAR(255), notes TEXT, FOREIGN KEY (owner_id) REFERENCES users (id))");
        old.execute("CREATE TABLE document_shares (id BIGINT AUTO_INCREMENT PRIMARY KEY, document_id BIGINT, "
                + "patient_id BIGINT, recipient_id BIGINT, consented_at DATETIME(6), expires_at DATETIME(6), "
                + "revoked_at DATETIME(6))");
        old.execute("CREATE TABLE audit_logs (id BIGINT AUTO_INCREMENT PRIMARY KEY, action VARCHAR(255), "
                + "actor_id BIGINT, document_id BIGINT, occurred_at DATETIME(6), details VARCHAR(500))");
        old.execute("CREATE TABLE file_chunks (id BIGINT AUTO_INCREMENT PRIMARY KEY, storage_name VARCHAR(255), "
                + "position_index INT, data MEDIUMBLOB)");

        String hash = new BCryptPasswordEncoder().encode("old-password-123");
        old.update("INSERT INTO users VALUES (7, 'Old Patient', 'old@example.test', ?, NULL)", hash);
        old.update("INSERT INTO users VALUES (8, 'Old Doctor', 'olddoc@example.test', ?, 'DOCTOR')", hash);
        old.update("INSERT INTO documents VALUES (5, 7, 'Old scan', 'Lab Reports', 'report.pdf', ?, '2025-03-01', "
                + "'2025-03-02 10:00:00', 'City Clinic', 13, 'application/pdf', 'fasting')", STORED);
        old.update("INSERT INTO document_shares VALUES (3, 5, 7, 8, '2025-03-03 10:00:00', NULL, NULL)");
        old.update("INSERT INTO audit_logs VALUES (9, 'SHARE_DOWNLOADED', 8, 5, '2025-03-04 10:00:00', 'old')");
        old.update("INSERT INTO file_chunks VALUES (1, ?, 0, ?)", STORED, "%PDF-1.4 ".getBytes());
        old.update("INSERT INTO file_chunks VALUES (2, ?, 1, ?)", STORED, "old!".getBytes());
    }

    @Test
    void oldAccountsRecordsSharesAndFilesStillWork() throws Exception {
        MockHttpSession patient = signIn("/login", "old@example.test", "/");
        MockHttpSession doctor = signIn("/doctor/login", "olddoc@example.test", "/doctor");

        page(patient, "/documents/5").andExpect(content().string(containsString("Old scan")))
                .andExpect(content().string(containsString("Hospital or doctor: City Clinic")))
                .andExpect(content().string(containsString("1 Mar 2025")));
        page(patient, "/documents/5/download").andExpect(content().bytes("%PDF-1.4 old!".getBytes()));
        page(patient, "/activity").andExpect(content().string(containsString("Old Doctor")));
        page(doctor, "/shares/3/view").andExpect(content().bytes("%PDF-1.4 old!".getBytes()));

        assertEquals(1, count("healthrecords"));
        assertEquals(1, count("sharingpermissions"));
        assertEquals(1, count("legacy_documents")); // the old rows are kept

        // A restart must not bring back a record the user deleted.
        mvc.perform(post("/documents/5/delete").session(patient)).andExpect(redirectedUrl("/documents"));
        setup.initializeDatabase();
        assertEquals(0, count("healthrecords"));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private MockHttpSession signIn(String form, String email, String home) throws Exception {
        return (MockHttpSession) mvc.perform(post(form).param("email", email).param("password", "old-password-123"))
                .andExpect(redirectedUrl(home)).andReturn().getRequest().getSession(false);
    }

    private ResultActions page(MockHttpSession session, String path) throws Exception {
        return mvc.perform(get(path).session(session)).andExpect(status().isOk());
    }
}
