package com.medivault.backend;

import com.medivault.backend.model.User;
import com.medivault.backend.repository.DocumentRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.spy;

@ExtendWith(MockitoExtension.class)
class FhirControllerTest {
    @Mock private UserRepository userRepository;
    @Mock private DocumentRepository documentRepository;
    @Mock private DocumentShareRepository shareRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(
                new FhirController(userRepository, documentRepository, shareRepository,
                        new DiskFileStore(java.nio.file.Path.of("target/test-storage")))).build();
    }

    @Test
    void patientResourceRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/fhir/Patient/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void patientResourceIsMappedFromAuthenticatedUser() throws Exception {
        User patient = spy(new User("Patient One", "patient@example.com", "hash"));
        when(patient.getId()).thenReturn(1L);
        when(userRepository.findById(1L)).thenReturn(Optional.of(patient));

        mockMvc.perform(get("/api/fhir/Patient/1").sessionAttr("userId", 1L))
                .andExpect(status().isOk());
    }

    @Test
    void anotherPatientCannotReadPatientResource() throws Exception {
        User patient = spy(new User("Patient One", "patient@example.com", "hash"));
        when(patient.getId()).thenReturn(2L);
        when(userRepository.findById(2L)).thenReturn(Optional.of(patient));

        mockMvc.perform(get("/api/fhir/Patient/1").sessionAttr("userId", 2L))
                .andExpect(status().isForbidden());
    }
}
