package com.medivault.backend;

import com.medivault.backend.model.AuditLog;
import com.medivault.backend.model.User;
import com.medivault.backend.repository.AuditLogRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

// Writes the activity history, including the address the request came from.
@Component
public class AuditTrail {

    private final AuditLogRepository repository;
    private final HttpServletRequest request;

    public AuditTrail(AuditLogRepository repository, HttpServletRequest request) {
        this.repository = repository;
        this.request = request;
    }

    // "target" is another user the action concerns, or null.
    public void record(User user, String action, String resource, Long resourceId, Long target) {
        repository.save(new AuditLog(user, action, resource, resourceId, target, request.getRemoteAddr()));
    }
}
