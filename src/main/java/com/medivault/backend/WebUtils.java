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

// Small helpers shared by the controllers.
final class WebUtils {

    private WebUtils() {
    }

    // Gives null if nobody is signed in.
    static Long userId(HttpSession session) {
        return session.getAttribute("userId") instanceof Long id ? id : null;
    }

    static ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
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
