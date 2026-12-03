package com.medivault.backend;

import com.medivault.backend.model.FileChunk;
import com.medivault.backend.repository.FileChunkRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * Keeps files in the SQL database, so they survive hosting that wipes its disk.
 * Each file is split into pieces because some databases limit the size of one row.
 */
@Component
public class DatabaseFileStore implements FileStore {

    static final int CHUNK_SIZE = 1024 * 1024;

    private final FileChunkRepository repository;
    private final FileStore olderFiles;

    public DatabaseFileStore(FileChunkRepository repository,
                             @Value("${medivault.storage-dir:backend-storage}") String storageDir) {
        this.repository = repository;
        this.olderFiles = new DiskFileStore(Path.of(storageDir));
    }

    @Override
    @Transactional
    public void save(String name, byte[] data) {
        for (int start = 0, position = 0; start < data.length; start += CHUNK_SIZE, position++) {
            repository.save(new FileChunk(name, position,
                    Arrays.copyOfRange(data, start, Math.min(data.length, start + CHUNK_SIZE))));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public byte[] read(String name) throws IOException {
        List<FileChunk> chunks = repository.findAllByStorageNameOrderByPosition(name);
        if (chunks.isEmpty()) return olderFiles.read(name);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (FileChunk chunk : chunks) data.write(chunk.getData());
        return data.toByteArray();
    }

    @Override
    @Transactional
    public void delete(String name) throws IOException {
        repository.deleteByStorageName(name);
        olderFiles.delete(name);
    }
}
