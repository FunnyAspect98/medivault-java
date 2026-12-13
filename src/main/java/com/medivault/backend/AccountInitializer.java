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

// Creates the admin and demo accounts on startup. Demo passwords are reset at every start.
@Component
public class AccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AccountInitializer.class);

    private final UserRepository userRepository;
    private final Profiles profiles;
    private final String email;
    private final String password;
    private final String demoPassword;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public AccountInitializer(UserRepository userRepository, Profiles profiles,
                      @Value("${medivault.admin.email:}") String email,
                      @Value("${medivault.admin.password:}") String password,
                      @Value("${medivault.demo.password:}") String demoPassword) {
        this.userRepository = userRepository;
        this.profiles = profiles;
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
        User existing = userRepository.findByEmailIgnoreCase(address).orElse(null);
        // The admin keeps a changed password; demo accounts go back to the published one.
        if (existing != null && (role == UserRole.ADMINISTRATOR
                || encoder.matches(secret, existing.getPasswordHash()))) return;
        if (secret.length() < minimum) {
            log.warn("{} not created: the password must be at least {} characters.", name, minimum);
            return;
        }
        User user = existing != null ? existing : new User(name, address, "", role);
        user.setPasswordHash(encoder.encode(secret));
        userRepository.save(user);
        if (role == UserRole.PATIENT) {
            profiles.patient(user);
        }
        if (role == UserRole.DOCTOR) {
            profiles.doctor(user);
        }
        log.info("{} account ready.", name);
    }
}
