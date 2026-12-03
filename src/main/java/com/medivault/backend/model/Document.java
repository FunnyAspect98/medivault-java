package com.medivault.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "documents")
public class Document {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false)
    private String category;

    @Column(nullable = false)
    private String filename;

    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "document_date", nullable = false)
    private LocalDate documentDate;

    @Column(name = "upload_timestamp", nullable = false)
    private Instant uploadTimestamp;

    @Column
    private String provider;

    @Column(name = "file_size")
    private Long fileSize;

    @Column(name = "content_type")
    private String contentType;

    @Column(columnDefinition = "TEXT")
    private String notes;

    protected Document() {
    }

    public Document(User owner, String title, String category, String filename, String filePath,
                    LocalDate documentDate, Instant uploadTimestamp, String provider, long fileSize,
                    String contentType, String notes) {
        this.owner = owner;
        this.title = title;
        this.category = category;
        this.filename = filename;
        this.filePath = filePath;
        this.documentDate = documentDate;
        this.uploadTimestamp = uploadTimestamp;
        this.provider = provider;
        this.fileSize = fileSize;
        this.contentType = contentType;
        this.notes = notes;
    }

    public Long getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public String getTitle() {
        return title;
    }

    public String getCategory() {
        return category;
    }

    public String getFilename() {
        return filename;
    }

    public String getFilePath() {
        return filePath;
    }

    public LocalDate getDocumentDate() {
        return documentDate;
    }

    public Instant getUploadTimestamp() {
        return uploadTimestamp;
    }

    public String getProvider() {
        return provider;
    }

    public Long getFileSize() {
        return fileSize;
    }

    public String getContentType() {
        return contentType;
    }

    public String getNotes() {
        return notes;
    }

    public void updateMetadata(String title, String category, String provider, LocalDate documentDate, String notes) {
        this.title = title;
        this.category = category;
        this.provider = provider;
        this.documentDate = documentDate;
        this.notes = notes;
    }
}
