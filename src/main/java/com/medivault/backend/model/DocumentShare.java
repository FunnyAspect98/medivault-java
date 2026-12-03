package com.medivault.backend.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "document_shares")
public class DocumentShare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "document_id", nullable = false)
    private Document document;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private User patient;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_id", nullable = false)
    private User recipient;

    @Column(name = "consented_at", nullable = false)
    private Instant consentedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected DocumentShare() {
    }

    public DocumentShare(Document document, User patient, User recipient, Instant consentedAt, Instant expiresAt) {
        this.document = document;
        this.patient = patient;
        this.recipient = recipient;
        this.consentedAt = consentedAt;
        this.expiresAt = expiresAt;
    }

    public Long getId() { return id; }
    public Document getDocument() { return document; }
    public User getPatient() { return patient; }
    public User getRecipient() { return recipient; }
    public Instant getConsentedAt() { return consentedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRevokedAt() { return revokedAt; }

    public boolean isActive(Instant now) {
        return revokedAt == null && (expiresAt == null || expiresAt.isAfter(now));
    }

    public void revoke(Instant revokedAt) {
        this.revokedAt = revokedAt;
    }
}
