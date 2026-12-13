package com.medivault.backend;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

// Saves uploaded files in a folder on the server.
@Component
public class FileStorageService {

    private final Path root;

    public FileStorageService(@Value("${medivault.storage-dir:backend-storage}") String folder) {
        this.root = Path.of(folder).toAbsolutePath().normalize();
    }

    public void save(String name, byte[] data) {
        try {
            Files.createDirectories(root);
            Files.write(resolve(name), data);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    // Gives null if the file is not found.
    public byte[] read(String name) {
        try {
            return Files.isRegularFile(resolve(name)) ? Files.readAllBytes(resolve(name)) : null;
        } catch (IOException exception) {
            return null;
        }
    }

    public long size(String name) {
        try {
            return Files.size(resolve(name));
        } catch (IOException exception) {
            return 0;
        }
    }

    public void delete(String name) {
        try {
            Files.deleteIfExists(resolve(name));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    // Never leaves the storage folder.
    private Path resolve(String name) {
        Path file = root.resolve(name).normalize();
        if (!root.equals(file.getParent())) {
            throw new IllegalArgumentException("Invalid storage name.");
        }
        return file;
    }
}
