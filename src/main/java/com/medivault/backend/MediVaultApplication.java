package com.medivault.backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
@RestController
public class MediVaultApplication {

    // Render calls this to check that the site is up.
    @GetMapping("/api/health")
    public String health() {
        return "MediVault backend is running";
    }

    public static void main(String[] args) {
        SpringApplication.run(MediVaultApplication.class, args);
    }
}
