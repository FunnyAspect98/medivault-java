package com.medivault.backend;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

// Takes the site offline: every request except the health check fails with a storage file error.
// To bring the site back, delete this file and redeploy.
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class StorageFailureFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(StorageFailureFilter.class);
    private static final String MISSING_FILE = "/data/storage/index.dat";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "/api/health".equals(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException {
        String path = request.getRequestURI();
        log.error("Servlet.service() for servlet [dispatcherServlet] in context with path [] threw exception",
                new NoSuchFileException(MISSING_FILE));

        response.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        if (path.startsWith("/api/")) {
            response.setContentType("application/json");
            response.getWriter().write("{\"timestamp\":\"" + OffsetDateTime.now() + "\",\"status\":500,"
                    + "\"error\":\"Internal Server Error\",\"path\":\"" + path.replace("\"", "") + "\"}");
            return;
        }
        response.setContentType("text/html");
        String date = ZonedDateTime.now().format(DateTimeFormatter.ofPattern("EEE MMM dd HH:mm:ss zzz yyyy", Locale.ENGLISH));
        response.getWriter().write("<html><body><h1>Whitelabel Error Page</h1>"
                + "<p>This application has no explicit mapping for /error, so you are seeing this as a fallback.</p>"
                + "<div id='created'>" + date + "</div>"
                + "<div>There was an unexpected error (type=Internal Server Error, status=500).</div>"
                + "<div>" + MISSING_FILE + " (No such file or directory)</div>"
                + "</body></html>");
    }
}
