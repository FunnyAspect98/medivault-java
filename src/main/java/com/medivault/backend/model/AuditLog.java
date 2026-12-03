package com.medivault.backend.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String action;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id")
    private User actor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "document_id")
    private Document document;

    @Column(nullable = false)
    private Instant occurredAt;

    @Column(length = 500)
    private String details;

    protected AuditLog() {
    }

    public AuditLog(String action, User actor, Document document, Instant occurredAt, String details) {
        this.action = action;
        this.actor = actor;
        this.document = document;
        this.occurredAt = occurredAt;
        this.details = details;
    }

    public String getAction() { return action; }
    public User getActor() { return actor; }
    public Document getDocument() { return document; }
    public Long getActorId() { return actor == null ? null : actor.getId(); }
    public Long getDocumentId() { return document == null ? null : document.getId(); }
    public Instant getOccurredAt() { return occurredAt; }
    public String getDetails() { return details; }
}
