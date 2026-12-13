package com.medivault.backend;

import com.medivault.backend.repository.DoctorRepository;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// The whole Doctor Portal story, from registration to revoked access.
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:portal;MODE=MySQL;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
class DoctorPortalTest {

    private static final byte[] PDF = "%PDF-1.4 portal".getBytes();
    private static final String PASSWORD = "password-123";

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private UserRepository users;
    @Autowired private DoctorRepository doctors;
    @Autowired private DocumentRepository documents;
    @Autowired private DocumentShareRepository shares;

    @Test
    void registrationApprovalSharingAndRevocation() throws Exception {
        // Registration saves both rows, and refuses duplicates.
        MockHttpSession doctor = (MockHttpSession) registerDoctor("Dr Asha Rao", "asha@example.test", "MH/12345")
                .andExpect(redirectedUrl("/doctor")).andReturn().getRequest().getSession(false);
        var user = users.findByEmailIgnoreCase("asha@example.test").orElseThrow();
        var profile = doctors.findByUserId(user.getId()).orElseThrow();
        assertEquals("DOCTOR", user.getRole().name());
        assertEquals("APPROVED", profile.getStatus());
        assertEquals("MH/12345", profile.getRegistrationNumber());
        registerDoctor("Copy", "asha@example.test", "XX/999").andExpect(content().string(containsString("email already exists")));
        registerDoctor("Copy", "copy@example.test", "mh/12345").andExpect(content().string(containsString("already in use")));
        assertEquals(true, users.findByEmailIgnoreCase("copy@example.test").isEmpty());

        // A newly registered doctor can be found straight away.
        MockHttpSession patient = registerPatient("Pat Portal", "portal.patient@example.test");
        open(patient, "/access?search=cardio").andExpect(content().string(containsString("Dr Asha Rao")))
                .andExpect(content().string(containsString("City Heart Clinic")));

        // Each login form accepts only its own kind of account.
        mvc.perform(post("/login").param("email", "asha@example.test").param("password", PASSWORD))
                .andExpect(content().string(containsString("Use Doctor Login")));
        mvc.perform(post("/doctor/login").param("email", "portal.patient@example.test").param("password", PASSWORD))
                .andExpect(content().string(containsString("Use Patient Login")));
        doctor = signIn("/doctor/login", "asha@example.test", PASSWORD, "/doctor");
        open(doctor, "/documents").andExpect(redirectedUrl("/doctor"));
        open(patient, "/doctor/records").andExpect(status().isForbidden());

        // Two records; only one is shared, view only, after a confirmation step.
        long shared = upload(patient, "Shared ECG", "Arrhythmia");
        long secret = upload(patient, "Private note", "Secret diagnosis");
        submit(patient, post("/access/confirm").param("doctorId", "" + profile.getId())
                .param("recordIds", "" + shared).param("permissionType", "VIEW"))
                .andExpect(content().string(containsString("Grant access")));
        assertEquals(0, shares.count());
        submit(patient, post("/access/grant").param("doctorId", "" + profile.getId())
                .param("recordIds", "" + shared).param("permissionType", "VIEW"))
                .andExpect(flash().attribute("notice", "Access granted."));
        long share = shares.findAll().getFirst().getId();

        open(doctor, "/doctor").andExpect(content().string(containsString("Shared ECG")));
        open(doctor, "/doctor/records").andExpect(content().string(containsString("Arrhythmia")))
                .andExpect(content().string(not(containsString("Secret diagnosis"))));
        open(doctor, "/shares/" + share + "/view").andExpect(content().bytes(PDF));
        open(doctor, "/shares/" + share + "/download").andExpect(status().isForbidden());
        open(doctor, "/documents/" + secret + "/view").andExpect(redirectedUrl("/doctor"));

        // Nobody but the owner can grant or revoke.
        submit(doctor, post("/access/grant").param("doctorId", "" + profile.getId())
                .param("recordIds", "" + secret).param("permissionType", "DOWNLOAD"))
                .andExpect(redirectedUrl("/doctor"));
        MockHttpSession stranger = registerPatient("Stranger", "stranger@example.test");
        submit(stranger, post("/access/grant").param("doctorId", "" + profile.getId())
                .param("recordIds", "" + secret).param("permissionType", "VIEW")).andExpect(status().isNotFound());
        submit(stranger, post("/shares/" + share + "/revoke")).andExpect(status().isNotFound());
        assertEquals(1, shares.count());

        // View and download replaces the first permission; the history keeps both.
        submit(patient, post("/access/grant").param("doctorId", "" + profile.getId())
                .param("recordIds", "" + shared).param("permissionType", "DOWNLOAD"));
        long second = shares.findAll().stream().filter(s -> s.isActive(Instant.now())).findFirst().orElseThrow().getId();
        open(doctor, "/shares/" + second + "/download").andExpect(content().bytes(PDF));

        // Revoking blocks the page, the file and the old address straight away.
        submit(patient, post("/shares/" + second + "/revoke")).andExpect(flash().attribute("notice", "Access revoked."));
        for (String path : new String[]{"", "/view", "/download"}) {
            open(doctor, "/shares/" + second + path).andExpect(status().isNotFound());
        }
        open(doctor, "/doctor/records").andExpect(content().string(not(containsString("Shared ECG"))));
        assertEquals(2, shares.count());
        assertNotNull(shares.findAll().get(1).getRevokedAt());
        open(patient, "/access").andExpect(content().string(containsString("Revoked")));

        // An expired permission stops working without anyone doing anything.
        submit(patient, post("/access/grant").param("doctorId", "" + profile.getId())
                .param("recordIds", "" + shared).param("permissionType", "VIEW").param("expires", "2999-01-01T10:00"));
        long third = shares.findAll().stream().filter(s -> s.isActive(Instant.now())).findFirst().orElseThrow().getId();
        jdbc.update("UPDATE sharingpermissions SET expires_at = '2000-01-01 00:00:00' WHERE permission_id = ?", third);
        open(doctor, "/shares/" + third + "/view").andExpect(status().isNotFound());

        // Only the doctor's live pages reload themselves; a reload would wipe a half-filled form.
        open(patient, "/upload").andExpect(content().string(not(containsString("http-equiv"))));
        open(doctor, "/doctor/profile").andExpect(content().string(not(containsString("http-equiv"))));
        open(doctor, "/doctor").andExpect(content().string(containsString("http-equiv=\"refresh\"")));

        // Profile changes are saved; role and registration number cannot be posted over.
        submit(doctor, post("/doctor/profile").param("phone", "+91 98765 43210").param("specialization", "Cardiology")
                .param("qualification", "MD, DM").param("hospital", "New Hospital").param("experience", "11")
                .param("registrationNumber", "HACK/1").param("role", "ADMINISTRATOR"))
                .andExpect(flash().attribute("notice", "Profile updated."));
        var updated = doctors.findByUserId(user.getId()).orElseThrow();
        assertEquals("New Hospital", updated.getHospital());
        assertEquals("MH/12345", updated.getRegistrationNumber());
        assertEquals("DOCTOR", users.findById(user.getId()).orElseThrow().getRole().name());

        // Fill in the rest of what the website offers, then every column must hold data somewhere.
        submit(patient, post("/profile/details").param("phone", "91234 56789").param("dateOfBirth", "2005-04-12")
                .param("gender", "Female").param("bloodGroup", "B+").param("address", "Mumbai")
                .param("emergencyContactName", "Asha").param("emergencyContactPhone", "98765 00000")
                .param("emergencyContactRelation", "Mother").param("allergies", "None")
                .param("medicalHistory", "Asthma"));
        mvc.perform(multipart("/upload").file(new MockMultipartFile("file", "full.pdf", "application/pdf", PDF))
                        .param("title", "Full record").param("category", "Lab Reports")
                        .param("documentDate", "2026-01-15").param("notes", "note").param("diagnosis", "d")
                        .param("medications", "m").param("labResults", "l").param("doctorId", "" + profile.getId())
                        .session(patient))
                .andExpect(status().is3xxRedirection());
        long full = documents.findAll().stream().mapToLong(d -> d.getId()).max().orElseThrow();
        open(patient, "/documents/" + full).andExpect(content().string(containsString("Dr Asha Rao")));
        for (String table : new String[]{"users", "patients", "doctors", "healthrecords", "sharingpermissions",
                "auditlogs"}) {
            for (String column : jdbc.queryForList("SELECT column_name FROM information_schema.columns "
                    + "WHERE table_schema = SCHEMA() AND LOWER(table_name) = ? ORDER BY ordinal_position", String.class, table)) {
                assertEquals(true, jdbc.queryForObject("SELECT COUNT(`" + column + "`) FROM " + table,
                        Integer.class) > 0, table + "." + column);
            }
        }

        for (String action : new String[]{"DOCTOR_REGISTERED", "DOCTOR_LOGIN", "SHARE_GRANTED", "SHARE_REVOKED",
                "SHARE_VIEWED", "SHARE_DOWNLOADED", "DOCTOR_PROFILE_UPDATED"}) {
            assertEquals(true, jdbc.queryForObject("SELECT COUNT(*) FROM auditlogs WHERE action = ?",
                    Integer.class, action) > 0, action);
        }
    }

    private ResultActions registerDoctor(String name, String email, String registration) throws Exception {
        return mvc.perform(post("/doctor/register").param("name", name).param("email", email)
                .param("password", PASSWORD).param("confirm", PASSWORD).param("phone", "98765 43210")
                .param("specialization", "Cardiology").param("qualification", "MD")
                .param("registrationNumber", registration).param("hospital", "City Heart Clinic")
                .param("experience", "10"));
    }

    private MockHttpSession registerPatient(String name, String email) throws Exception {
        return (MockHttpSession) mvc.perform(post("/register").param("name", name).param("email", email)
                        .param("password", PASSWORD).param("confirm", PASSWORD))
                .andExpect(redirectedUrl("/")).andReturn().getRequest().getSession(false);
    }

    private MockHttpSession signIn(String form, String email, String password, String home) throws Exception {
        return (MockHttpSession) mvc.perform(post(form).param("email", email).param("password", password))
                .andExpect(redirectedUrl(home)).andReturn().getRequest().getSession(false);
    }

    private ResultActions open(MockHttpSession session, String path) throws Exception {
        return mvc.perform(get(path).session(session));
    }

    private ResultActions submit(MockHttpSession session, MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.session(session));
    }

    private long upload(MockHttpSession patient, String title, String diagnosis) throws Exception {
        mvc.perform(multipart("/upload").file(new MockMultipartFile("file", "scan.pdf", "application/pdf", PDF))
                        .param("title", title).param("category", "Lab Reports").param("documentDate", "2026-01-15")
                        .param("diagnosis", diagnosis).session(patient))
                .andExpect(status().is3xxRedirection());
        return documents.findAll().stream().mapToLong(d -> d.getId()).max().orElseThrow();
    }
}
