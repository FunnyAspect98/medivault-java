package com.medivault.backend;

import com.medivault.backend.model.FileChunk;
import com.medivault.backend.repository.FileChunkRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

// Saves uploaded files in the database, so they survive restarts of the server.
@Component
public class FileStorageService {

    private static final int CHUNK_SIZE = 1024 * 1024;

    private final FileChunkRepository repository;
    private final Path olderFiles; // uploads that were saved in a folder

    public FileStorageService(FileChunkRepository repository,
                              @Value("${medivault.storage-dir:backend-storage}") String folder) {
        this.repository = repository;
        this.olderFiles = Path.of(folder).toAbsolutePath().normalize();
    }

    @Transactional
    public void save(String name, byte[] data) {
        for (int start = 0, position = 0; start < data.length; start += CHUNK_SIZE, position++) {
            byte[] part = Arrays.copyOfRange(data, start, Math.min(data.length, start + CHUNK_SIZE));
            repository.save(new FileChunk(name, position, part));
        }
    }

    // Gives null if the file is not found.
    @Transactional(readOnly = true)
    public byte[] read(String name) {
        List<FileChunk> chunks = repository.findAllByStorageNameOrderByPosition(name);
        if (chunks.isEmpty()) {
            return readFromFolder(name);
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        chunks.forEach(chunk -> data.writeBytes(chunk.getData()));
        return data.toByteArray();
    }

    @Transactional(readOnly = true)
    public long size(String name) {
        byte[] data = read(name);
        return data == null ? 0 : data.length;
    }

    @Transactional
    public void delete(String name) {
        repository.deleteByStorageName(name);
    }

    private byte[] readFromFolder(String name) {
        Path file = olderFiles.resolve(name).normalize();
        try {
            boolean inside = olderFiles.equals(file.getParent());
            return inside && Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        } catch (IOException exception) {
            return null;
        }
    }
}
