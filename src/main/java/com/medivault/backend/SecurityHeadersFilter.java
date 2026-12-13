package com.medivault.backend;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

// Adds security headers to every response. The site uses no scripts, so none are allowed.
@Component
public class SecurityHeadersFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getRequestURI();
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "SAMEORIGIN");
        response.setHeader("Referrer-Policy", "no-referrer");
        // The browser's own PDF viewer needs a looser policy on the file itself.
        response.setHeader("Content-Security-Policy", path.endsWith("/view")
                ? "frame-ancestors 'self'"
                : "default-src 'self'; script-src 'none'; object-src 'none'; base-uri 'none'; "
                        + "form-action 'self'; frame-ancestors 'self'");
        if (!path.endsWith(".css") && !path.endsWith(".svg")) {
            response.setHeader("Cache-Control", "no-store");
        }
        chain.doFilter(request, response);
    }
}
