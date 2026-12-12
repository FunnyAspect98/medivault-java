package com.medivault.backend;

import com.medivault.backend.model.Document;
import jakarta.servlet.http.HttpSession;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Map;

// Small helpers shared by the controllers.
final class Web {

    private Web() {
    }

    // Gives null if nobody is signed in.
    static Long userId(HttpSession session) {
        return session.getAttribute("userId") instanceof Long id ? id : null;
    }

    static ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("message", message));
    }

    static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    // Gives null if the stored file cannot be read.
    static byte[] read(FileStore store, Document document) {
        try {
            return store.read(document.getFilePath());
        } catch (IOException exception) {
            return null;
        }
    }

    // Inline shows the file inside the page; otherwise the browser saves it.
    static ResponseEntity<Resource> file(Document document, byte[] data, boolean inline) {
        String type = document.getContentType() == null
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE : document.getContentType();
        ContentDisposition disposition = (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(document.getFilename()).build();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(type))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(new ByteArrayResource(data));
    }
}
