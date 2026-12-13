package com.medivault.backend.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "auditlogs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "log_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false)
    private String action;

    private String resource;

    @Column(name = "resource_id")
    private Long resourceId;

    @Column(name = "target_user_id")
    private Long targetUserId;

    @Column(name = "ip_address")
    private String ipAddress;

    @Column(name = "timestamp", nullable = false)
    private Instant occurredAt = Instant.now();

    protected AuditLog() {
    }

    public AuditLog(User user, String action, String resource, Long resourceId, Long targetUserId, String ipAddress) {
        this.user = user;
        this.action = action;
        this.resource = resource;
        this.resourceId = resourceId;
        this.targetUserId = targetUserId;
        this.ipAddress = ipAddress;
    }

    public User getUser() { return user; }
    public String getAction() { return action; }
    public String getResource() { return resource; }
    public Long getResourceId() { return resourceId; }
    public String getIpAddress() { return ipAddress; }
    public Instant getOccurredAt() { return occurredAt; }
}
