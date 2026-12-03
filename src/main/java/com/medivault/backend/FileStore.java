package com.medivault.backend;

import java.io.IOException;

/** Where the bytes of uploaded documents are kept. */
public interface FileStore {

    void save(String name, byte[] data) throws IOException;

    /** Returns null when no file is stored under this name. */
    byte[] read(String name) throws IOException;

    void delete(String name) throws IOException;
}
