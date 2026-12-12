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

// Creates the admin and demo accounts on startup, if they do not exist.
@Component
public class AdminSetup implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSetup.class);

    private final UserRepository userRepository;
    private final String email;
    private final String password;
    private final String demoPassword;

    public AdminSetup(UserRepository userRepository,
                      @Value("${medivault.admin.email:}") String email,
                      @Value("${medivault.admin.password:}") String password,
                      @Value("${medivault.demo.password:}") String demoPassword) {
        this.userRepository = userRepository;
        this.email = email.trim().toLowerCase(Locale.ROOT);
        this.password = password;
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!email.isEmpty()) create("Administrator", email, password, 12, UserRole.ADMINISTRATOR);
        // No demo accounts unless a password was chosen for them.
        if (!demoPassword.isEmpty()) {
            create("Demo Patient", "patient@demo.test", demoPassword, 8, UserRole.PATIENT);
            create("Demo Doctor", "doctor@demo.test", demoPassword, 8, UserRole.DOCTOR);
        }
    }

    private void create(String name, String address, String secret, int minimum, UserRole role) {
        if (userRepository.findByEmailIgnoreCase(address).isPresent()) return;
        if (secret.length() < minimum) {
            log.warn("{} not created: the password must be at least {} characters.", name, minimum);
            return;
        }
        userRepository.save(new User(name, address, new BCryptPasswordEncoder().encode(secret), role));
        log.info("{} account created.", name);
    }
}
