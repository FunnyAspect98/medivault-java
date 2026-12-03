package com.medivault.backend;

import com.medivault.backend.model.AuditLog;
import com.medivault.backend.repository.AuditLogRepository;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

/** Lets a signed-in user see their own actions and every access to their documents. */
@RestController
@RequestMapping("/api/activity")
public class AuditController {

    private final AuditLogRepository auditLogRepository;

    public AuditController(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<?> mine(HttpSession session) {
        if (!(session.getAttribute("userId") instanceof Long userId)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Please sign in."));
        }
        return ResponseEntity.ok(auditLogRepository.findVisibleTo(userId).stream()
                .map(log -> ActivityResponse.from(log, userId)).toList());
    }

    public record ActivityResponse(String action, String actorName, boolean byYou, String documentTitle,
                                   Instant occurredAt, String details) {
        static ActivityResponse from(AuditLog log, Long viewerId) {
            return new ActivityResponse(log.getAction(),
                    log.getActor() == null ? "Unknown" : log.getActor().getName(),
                    viewerId.equals(log.getActorId()),
                    log.getDocument() == null ? null : log.getDocument().getTitle(),
                    log.getOccurredAt(), log.getDetails());
        }
    }
}
