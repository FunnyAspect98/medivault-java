package com.medivault.backend;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Keeps files in one folder. Used for files uploaded before database storage, and by tests. */
class DiskFileStore implements FileStore {

    private final Path root;

    DiskFileStore(Path root) {
        this.root = root.toAbsolutePath().normalize();
    }

    @Override
    public void save(String name, byte[] data) throws IOException {
        Files.createDirectories(root);
        Files.write(resolve(name), data);
    }

    @Override
    public byte[] read(String name) throws IOException {
        Path file = resolve(name);
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    }

    @Override
    public void delete(String name) throws IOException {
        Files.deleteIfExists(resolve(name));
    }

    private Path resolve(String name) throws IOException {
        Path file = root.resolve(name).normalize();
        if (!root.equals(file.getParent())) throw new IOException("Invalid storage name.");
        return file;
    }
}
