package com.medivault.backend.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "sharingpermissions")
public class DocumentShare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "permission_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private Doctor doctor;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "record_id", nullable = false)
    private Document document;

    @Column(name = "permission_type", nullable = false)
    private String permissionType = "VIEW";

    @Column(nullable = false)
    private String status = "ACTIVE";

    @Column(name = "granted_at", nullable = false)
    private Instant grantedAt = Instant.now();

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected DocumentShare() {
    }

    public DocumentShare(Document document, Patient patient, Doctor doctor, String permissionType,
                         Instant expiresAt) {
        this.document = document;
        this.patient = patient;
        this.doctor = doctor;
        this.permissionType = permissionType;
        this.expiresAt = expiresAt;
    }

    public Long getId() { return id; }
    public Document getDocument() { return document; }
    public User getPatient() { return patient.getUser(); }
    public User getRecipient() { return doctor.getUser(); }
    public Long getPatientNumber() { return patient.getId(); }
    public Instant getGrantedAt() { return grantedAt; }
    public Instant getRevokedAt() { return revokedAt; }
    public boolean canDownload() { return permissionType.equals("DOWNLOAD"); }

    // ACTIVE, EXPIRED or REVOKED.
    public String state(Instant now) {
        if (isActive(now)) {
            return "ACTIVE";
        }
        return status.equals("REVOKED") ? "REVOKED" : "EXPIRED";
    }
    public Instant getExpiresAt() { return expiresAt; }

    public boolean isActive(Instant now) {
        return status.equals("ACTIVE") && (expiresAt == null || expiresAt.isAfter(now));
    }

    public void revoke() {
        if (!status.equals("REVOKED")) {
            status = "REVOKED";
            revokedAt = Instant.now();
        }
    }
}
