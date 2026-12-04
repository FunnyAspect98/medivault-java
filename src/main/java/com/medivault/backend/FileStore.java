package com.medivault.backend;

import java.io.IOException;

// Storage for uploaded files.
public interface FileStore {

    void save(String name, byte[] data) throws IOException;

    // Gives null if the file is not found.
    byte[] read(String name) throws IOException;

    void delete(String name) throws IOException;
}
