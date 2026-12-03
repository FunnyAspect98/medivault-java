package com.medivault.backend;

import com.medivault.backend.model.User;
import com.medivault.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@ExtendWith(MockitoExtension.class)
@SuppressWarnings("null")
class AuthControllerTest {

    @Mock
    private UserRepository userRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new AuthController(userRepository)).build();
    }

    @Test
    void registrationHashesPasswordAndReturnsCreated() throws Exception {
        when(userRepository.findByEmailIgnoreCase("alex@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alex Morgan","email":"Alex@Example.com","password":"secure-pass"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Alex Morgan"))
                .andExpect(jsonPath("$.email").value("alex@example.com"));
    }

    @Test
    void registrationRotatesSessionId() throws Exception {
        when(userRepository.findByEmailIgnoreCase("alex@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        org.springframework.mock.web.MockHttpSession session = new org.springframework.mock.web.MockHttpSession();
        String originalId = session.getId();

        var result = mockMvc.perform(post("/api/auth/register")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alex Morgan","email":"alex@example.com","password":"secure-pass"}
                                """))
                .andExpect(status().isCreated())
                .andReturn();

        assertNotEquals(originalId, result.getRequest().getSession(false).getId());
    }

    @Test
    void loginRotatesSessionId() throws Exception {
        String hash = new BCryptPasswordEncoder().encode("secure-pass");
        when(userRepository.findByEmailIgnoreCase("alex@example.com"))
                .thenReturn(Optional.of(new User("Alex Morgan", "alex@example.com", hash)));
        org.springframework.mock.web.MockHttpSession session = new org.springframework.mock.web.MockHttpSession();
        String originalId = session.getId();

        var result = mockMvc.perform(post("/api/auth/login")
                        .session(session)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alex@example.com","password":"secure-pass"}
                                """))
                .andExpect(status().isOk())
                .andReturn();

        assertNotEquals(originalId, result.getRequest().getSession(false).getId());
    }

    @Test
    void duplicateEmailReturnsConflict() throws Exception {
        when(userRepository.findByEmailIgnoreCase("alex@example.com"))
                .thenReturn(Optional.of(new User("Alex Morgan", "alex@example.com", "hash")));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Alex Morgan","email":"alex@example.com","password":"secure-pass"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("An account with that email already exists."));
    }

    @Test
    void incorrectPasswordReturnsUnauthorized() throws Exception {
        String hash = new BCryptPasswordEncoder().encode("secure-pass");
        when(userRepository.findByEmailIgnoreCase("alex@example.com"))
                .thenReturn(Optional.of(new User("Alex Morgan", "alex@example.com", hash)));

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"alex@example.com","password":"wrong-pass"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Incorrect email or password."));
    }

    @Test
    void currentUserReturnsUserFromSession() throws Exception {
        User user = new User("Alex Morgan", "alex@example.com", "hash");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        org.springframework.mock.web.MockHttpSession session = new org.springframework.mock.web.MockHttpSession();
        session.setAttribute("userId", 1L);

        mockMvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Alex Morgan"))
                .andExpect(jsonPath("$.email").value("alex@example.com"));
    }
}
