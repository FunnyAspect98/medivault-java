package com.medivault.backend;

import com.medivault.backend.model.FileChunk;
import com.medivault.backend.repository.FileChunkRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;

// Saves uploaded files in the database, split into small parts.
@Component
public class FileStorageService {

    private static final int CHUNK_SIZE = 1024 * 1024;

    private final FileChunkRepository repository;

    public FileStorageService(FileChunkRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public void save(String name, byte[] data) {
        for (int start = 0, position = 0; start < data.length; start += CHUNK_SIZE, position++) {
            repository.save(new FileChunk(name, position,
                    Arrays.copyOfRange(data, start, Math.min(data.length, start + CHUNK_SIZE))));
        }
    }

    // Gives null if the file is not found.
    @Transactional(readOnly = true)
    public byte[] read(String name) {
        List<FileChunk> chunks = repository.findAllByStorageNameOrderByPosition(name);
        if (chunks.isEmpty()) return null;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        chunks.forEach(chunk -> data.writeBytes(chunk.getData()));
        return data.toByteArray();
    }

    @Transactional
    public void delete(String name) {
        repository.deleteByStorageName(name);
    }
}
