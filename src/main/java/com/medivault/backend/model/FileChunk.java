package com.medivault.backend.model;

import jakarta.persistence.*;

@Entity
@Table(name = "file_chunks",
        uniqueConstraints = @UniqueConstraint(columnNames = {"storage_name", "position_index"}))
public class FileChunk {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "storage_name", nullable = false)
    private String storageName;

    @Column(name = "position_index", nullable = false)
    private int position;

    @Lob
    @Column(nullable = false, length = 2 * 1024 * 1024)
    private byte[] data;

    protected FileChunk() {
    }

    public FileChunk(String storageName, int position, byte[] data) {
        this.storageName = storageName;
        this.position = position;
        this.data = data;
    }

    public byte[] getData() { return data; }
}
