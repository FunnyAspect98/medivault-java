package com.medivault.backend.model;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Locale;

@Entity
@Table(name = "healthrecords")
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "record_id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patient_id", nullable = false)
    private Patient patient;

    // The doctor who treated the patient, if one was chosen. This does not give that doctor access.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id")
    private Doctor doctor;

    @Column(nullable = false)
    private String title;

    @Column(name = "record_type", nullable = false)
    private String category;

    @Column(name = "description", columnDefinition = "TEXT")
    private String notes;

    @Column(name = "document_url", nullable = false)
    private String storedName;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private String diagnosis;
    private String medications;

    @Column(name = "lab_results")
    private String labResults;

    protected Document() {
    }

    // documentUrl is the stored name: a 36 character id, a dash, then the file's own name.
    public Document(Patient patient, String title, String category, String documentUrl,
                    LocalDate documentDate, String notes) {
        this.patient = patient;
        this.storedName = documentUrl;
        updateMetadata(title, category, documentDate, notes);
    }

    public Long getId() { return id; }
    public String getTitle() { return title; }
    public String getCategory() { return category; }
    public String getStoredName() { return storedName; }
    public String getFilename() { return storedName.substring(37); }
    public String getNotes() { return notes; }
    public String getDiagnosis() { return diagnosis; }
    public String getMedications() { return medications; }
    public String getLabResults() { return labResults; }
    public Patient getPatient() { return patient; }
    public Doctor getDoctor() { return doctor; }

    public void setDoctor(Doctor doctor) {
        this.doctor = doctor;
    }

    public void updateClinical(String diagnosis, String medications, String labResults) {
        this.diagnosis = diagnosis;
        this.medications = medications;
        this.labResults = labResults;
    }

    public LocalDate getDocumentDate() { return LocalDate.ofInstant(createdAt, ZoneOffset.UTC); }
    public Instant getUpdatedAt() { return updatedAt; }

    public String getContentType() {
        String name = storedName.toLowerCase(Locale.ROOT);
        return name.endsWith(".pdf") ? "application/pdf" : name.endsWith(".png") ? "image/png" : "image/jpeg";
    }

    // created_at holds the date of the record, saved at midday so it never shifts.
    public void updateMetadata(String title, String category, LocalDate documentDate, String notes) {
        this.title = title;
        this.category = category;
        this.createdAt = documentDate.atTime(12, 0).toInstant(ZoneOffset.UTC);
        this.notes = notes;
        this.updatedAt = Instant.now();
    }
}
