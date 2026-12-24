package com.krikbuzz.live.config;

import com.krikbuzz.live.auth.entity.Role;
import com.krikbuzz.live.auth.entity.User;
import com.krikbuzz.live.auth.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Idempotent, authoritative admin seeder.
 * On every startup:
 * - Ensures the configured ADMIN_EMAIL exists with role=admin and BCrypt hash matching ADMIN_PASSWORD.
 * - Demotes any previously seeded admin whose email differs from ADMIN_EMAIL to role=fan.
 * - Never logs admin emails or passwords.
 */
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
    @Transactional
    public void run(ApplicationArguments args) {
        AppProperties.Security security = props.security();
        if (security == null
                || security.adminEmail() == null || security.adminEmail().isBlank()
                || security.adminPassword() == null || security.adminPassword().isBlank()) {
            return;
        }

        String targetEmail = security.adminEmail().trim().toLowerCase(Locale.ROOT);
        String rawPassword = security.adminPassword();

        // Demote any previous admin account if ADMIN_EMAIL changed.
        List<User> existingAdmins = userRepository.findByRole(Role.ADMIN);
        int demoted = 0;
        for (User admin : existingAdmins) {
            if (admin.getEmail() == null || !admin.getEmail().trim().toLowerCase(Locale.ROOT).equals(targetEmail)) {
                admin.setRole(Role.FAN);
                userRepository.save(admin);
                demoted++;
            }
        }
        if (demoted > 0) {
            log.info("Demoted {} previous admin account(s) to fan after ADMIN_EMAIL change", demoted);
        }

        userRepository.findByEmailIgnoreCase(targetEmail).ifPresentOrElse(existing -> {
            boolean changed = false;
            if (existing.getRole() != Role.ADMIN) {
                existing.setRole(Role.ADMIN);
                changed = true;
            }
            if (!passwordEncoder.matches(rawPassword, existing.getPasswordHash())) {
                existing.setPasswordHash(passwordEncoder.encode(rawPassword));
                changed = true;
            }
            if (changed) {
                userRepository.save(existing);
                log.info("Synchronized configured admin account");
            }
        }, () -> {
            User admin = new User(
                    UUID.randomUUID(),
                    targetEmail,
                    passwordEncoder.encode(rawPassword),
                    "Admin",
                    Role.ADMIN,
                    Instant.now()
            );
            userRepository.save(admin);
            log.info("Created configured admin account");
        });
    }
}
