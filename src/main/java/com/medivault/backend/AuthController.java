package com.medivault.backend;

import com.medivault.backend.model.User;
import com.medivault.backend.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Locale;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    private final LoginAttemptLimiter loginLimiter = new LoginAttemptLimiter();

    public AuthController(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody(required = false) RegistrationRequest request,
                                      HttpSession session, HttpServletRequest httpRequest) {
        if (request == null || isBlank(request.name()) || !isValidEmail(request.email())
                || !isValidPassword(request.password())) {
            return error(HttpStatus.BAD_REQUEST,
                    "Name, a valid email, and a password of at least 8 characters are required.");
        }
        if (request.name().trim().length() > 100 || request.email().trim().length() > 254) {
            return error(HttpStatus.BAD_REQUEST, "Name or email is too long.");
        }

        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (userRepository.findByEmailIgnoreCase(email).isPresent()) {
            return error(HttpStatus.CONFLICT, "An account with that email already exists.");
        }

        try {
            User user = userRepository.save(
                    new User(request.name().trim(), email, passwordEncoder.encode(request.password())));
            httpRequest.changeSessionId();
            session.setAttribute("userId", user.getId());
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(new AuthResponse(user.getId(), user.getName(), user.getEmail(), user.getRole().name()));
        } catch (DataIntegrityViolationException exception) {
            return error(HttpStatus.CONFLICT, "An account with that email already exists.");
        }
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody(required = false) LoginRequest request,
                                   HttpSession session, HttpServletRequest httpRequest) {
        if (request == null || !isValidEmail(request.email()) || isBlank(request.password())
                || request.password().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            return error(HttpStatus.BAD_REQUEST, "Email and password are required.");
        }

        String email = request.email().trim().toLowerCase(Locale.ROOT);
        String attemptKey = email + "|" + httpRequest.getRemoteAddr();
        if (loginLimiter.isBlocked(attemptKey)) {
            return error(HttpStatus.TOO_MANY_REQUESTS, "Too many failed attempts. Try again in 15 minutes.");
        }
        User user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            loginLimiter.recordFailure(attemptKey);
            return error(HttpStatus.UNAUTHORIZED, "Incorrect email or password.");
        }
        loginLimiter.reset(attemptKey);

        httpRequest.changeSessionId();
        session.setAttribute("userId", user.getId());
        return ResponseEntity.ok(new AuthResponse(user.getId(), user.getName(), user.getEmail(), user.getRole().name()));
    }

    @GetMapping("/me")
    public ResponseEntity<?> currentUser(HttpSession session) {
        Object sessionUserId = session.getAttribute("userId");
        if (!(sessionUserId instanceof Long userId)) {
            return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        }
        User user = userRepository.findById(userId).orElse(null);
        return user == null
                ? error(HttpStatus.UNAUTHORIZED, "Please sign in.")
                : ResponseEntity.ok(new AuthResponse(user.getId(), user.getName(), user.getEmail(), user.getRole().name()));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpSession session) {
        session.invalidate();
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password")
    public ResponseEntity<?> changePassword(@RequestBody(required = false) PasswordRequest request,
                                            HttpSession session, HttpServletRequest httpRequest) {
        if (!(session.getAttribute("userId") instanceof Long userId)) {
            return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        }
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        if (request == null || !isValidPassword(request.newPassword())) {
            return error(HttpStatus.BAD_REQUEST, "The new password must be 8 to 72 characters.");
        }
        String attemptKey = "password|" + userId;
        if (loginLimiter.isBlocked(attemptKey)) {
            return error(HttpStatus.TOO_MANY_REQUESTS, "Too many failed attempts. Try again in 15 minutes.");
        }
        if (request.currentPassword() == null
                || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            loginLimiter.recordFailure(attemptKey);
            return error(HttpStatus.BAD_REQUEST, "The current password is not correct.");
        }
        loginLimiter.reset(attemptKey);
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        httpRequest.changeSessionId();
        return ResponseEntity.noContent().build();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static boolean isValidEmail(String value) {
        return value != null && value.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    }

    private static boolean isValidPassword(String value) {
        return value != null && value.length() >= 8
                && value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72;
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status.value()).body(Map.of("message", message));
    }

    public record RegistrationRequest(String name, String email, String password) {
    }

    public record LoginRequest(String email, String password) {
    }

    public record PasswordRequest(String currentPassword, String newPassword) {
    }

    public record AuthResponse(Long id, String name, String email, String role) {
        public AuthResponse(Long id, String name, String email) {
            this(id, name, email, "PATIENT");
        }
    }
}
