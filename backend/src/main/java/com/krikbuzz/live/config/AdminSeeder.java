package com.krikbuzz.live.config;

import com.krikbuzz.live.auth.Role;
import com.krikbuzz.live.auth.User;
import com.krikbuzz.live.auth.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Component
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AppProperties props;

    public AdminSeeder(UserRepository userRepository,
                       PasswordEncoder passwordEncoder,
                       AppProperties props) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        AppProperties.Security security = props.security();
        if (security.adminEmail() == null || security.adminEmail().isBlank()
                || security.adminPassword() == null || security.adminPassword().isBlank()) {
            return;
        }
        String email = security.adminEmail().trim().toLowerCase(Locale.ROOT);
        userRepository.findByEmailIgnoreCase(email).ifPresentOrElse(existing -> {
            if (existing.getRole() == Role.ADMIN
                    && !passwordEncoder.matches(security.adminPassword(), existing.getPasswordHash())) {
                existing.setPasswordHash(passwordEncoder.encode(security.adminPassword()));
                userRepository.save(existing);
                log.info("Synced password for configured admin user {}", email);
            } else if (existing.getRole() != Role.ADMIN) {
                log.warn("Configured admin email {} already exists with role {}; not overwriting",
                        email, existing.getRole());
            }
        }, () -> {
            User admin = new User(
                    UUID.randomUUID(),
                    email,
                    passwordEncoder.encode(security.adminPassword()),
                    "Admin",
                    Role.ADMIN,
                    Instant.now()
            );
            userRepository.save(admin);
            log.info("Seeded admin user {}", email);
        });
    }
}
