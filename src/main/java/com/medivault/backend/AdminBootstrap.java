package com.medivault.backend;

import com.medivault.backend.model.User;
import com.medivault.backend.model.UserRole;
import com.medivault.backend.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Locale;

/** Creates the first administrator from ADMIN_EMAIL / ADMIN_PASSWORD. Never changes an existing account. */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository userRepository;
    private final String email;
    private final String password;

    public AdminBootstrap(UserRepository userRepository,
                          @Value("${medivault.admin.email:}") String email,
                          @Value("${medivault.admin.password:}") String password) {
        this.userRepository = userRepository;
        this.email = email.trim().toLowerCase(Locale.ROOT);
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isEmpty()) return;
        if (userRepository.findByEmailIgnoreCase(email).isPresent()) return;
        if (password.length() < 12) {
            log.warn("Administrator not created: ADMIN_PASSWORD must be at least 12 characters.");
            return;
        }
        userRepository.save(new User("Administrator", email,
                new BCryptPasswordEncoder().encode(password), UserRole.ADMINISTRATOR));
        log.info("Administrator account created.");
    }
}
