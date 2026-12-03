package com.medivault.backend;

import com.medivault.backend.model.AuditLog;
import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.AuditLogRepository;
import com.medivault.backend.repository.DocumentShareRepository;
import com.medivault.backend.repository.UserRepository;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    private final DocumentShareRepository shareRepository;

    public AdminController(UserRepository userRepository, AuditLogRepository auditLogRepository,
                           DocumentShareRepository shareRepository) {
        this.shareRepository = shareRepository;
        this.userRepository = userRepository;
        this.auditLogRepository = auditLogRepository;
    }

    @GetMapping("/users")
    public ResponseEntity<?> users(HttpSession session) {
        User actor = currentUser(session);
        if (actor == null) return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        if (actor.getRole() != UserRole.ADMINISTRATOR) return error(HttpStatus.FORBIDDEN, "Administrator access required.");
        return ResponseEntity.ok(userRepository.findAll().stream()
                .map(user -> new UserSummary(user.getId(), user.getName(), user.getEmail(), user.getRole().name()))
                .toList());
    }

    @Transactional
    @PatchMapping("/users/{id}/role")
    public ResponseEntity<?> setRole(@PathVariable Long id, @RequestBody RoleRequest request, HttpSession session) {
        User actor = currentUser(session);
        if (actor == null) return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        if (actor.getRole() != UserRole.ADMINISTRATOR) return error(HttpStatus.FORBIDDEN, "Administrator access required.");
        User target = userRepository.findById(id).orElse(null);
        if (target == null || request == null || request.role() == null) return error(HttpStatus.BAD_REQUEST, "User and role are required.");
        try {
            UserRole role = UserRole.valueOf(request.role().trim().toUpperCase(java.util.Locale.ROOT));
            if (java.util.Objects.equals(actor.getId(), target.getId()) && role != UserRole.ADMINISTRATOR) {
                return error(HttpStatus.BAD_REQUEST, "You cannot remove your own administrator access.");
            }
            // A user who is no longer a doctor loses access to everything shared with them.
            if (target.getRole() == UserRole.DOCTOR && role != UserRole.DOCTOR) {
                shareRepository.findAllByRecipientIdOrderByConsentedAtDesc(target.getId()).stream()
                        .filter(share -> share.isActive(Instant.now()))
                        .forEach(share -> share.revoke(Instant.now()));
            }
            target.setRole(role);
            userRepository.save(target);
            auditLogRepository.save(new AuditLog("ROLE_CHANGED", actor, null, Instant.now(), "Administrator changed a user role."));
            return ResponseEntity.ok(Map.of("id", target.getId(), "role", target.getRole().name()));
        } catch (IllegalArgumentException exception) {
            return error(HttpStatus.BAD_REQUEST, "Unsupported role.");
        }
    }

    @GetMapping("/audit")
    public ResponseEntity<?> audit(HttpSession session) {
        User actor = currentUser(session);
        if (actor == null) return error(HttpStatus.UNAUTHORIZED, "Please sign in.");
        if (actor.getRole() != UserRole.ADMINISTRATOR) return error(HttpStatus.FORBIDDEN, "Administrator access required.");
        return ResponseEntity.ok(auditLogRepository.findAllByOrderByOccurredAtDesc().stream().map(AuditResponse::from).toList());
    }

    private User currentUser(HttpSession session) {
        Object value = session.getAttribute("userId");
        return value instanceof Long id ? userRepository.findById(id).orElse(null) : null;
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }

    public record RoleRequest(String role) {}
    public record UserSummary(Long id, String name, String email, String role) {}
    public record AuditResponse(String action, Long actorId, Long documentId, Instant occurredAt, String details) {
        static AuditResponse from(AuditLog log) {
            return new AuditResponse(log.getAction(), log.getActorId(), log.getDocumentId(), log.getOccurredAt(), log.getDetails());
        }
    }
}
