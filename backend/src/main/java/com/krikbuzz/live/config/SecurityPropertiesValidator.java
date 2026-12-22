package com.krikbuzz.live.config;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Fails fast on startup outside the "local" and "test" profiles when required
 * security secrets (JWT_SECRET, ADMIN_PASSWORD) are missing or weak.
 */
@Component
public class SecurityPropertiesValidator {

    private static final Set<String> RELAXED_PROFILES = Set.of("local", "test");

    public SecurityPropertiesValidator(AppProperties props, Environment env) {
        validate(props, env.getActiveProfiles());
    }

    static void validate(AppProperties props, String[] activeProfiles) {
        boolean relaxed = activeProfiles != null && Arrays.stream(activeProfiles)
                .anyMatch(p -> RELAXED_PROFILES.contains(p.toLowerCase()));
        if (relaxed) {
            return;
        }

        AppProperties.Security security = props == null ? null : props.security();
        List<String> missing = new ArrayList<>();

        String jwtSecret = security == null ? null : security.jwtSecret();
        if (jwtSecret == null || jwtSecret.isBlank()) {
            missing.add("JWT_SECRET");
        } else if (jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 bytes long");
        }

        String adminPassword = security == null ? null : security.adminPassword();
        if (adminPassword == null || adminPassword.isBlank()) {
            missing.add("ADMIN_PASSWORD");
        }

        if (!missing.isEmpty()) {
            throw new IllegalStateException(
                    "Missing required security configuration outside 'local'/'test' profile: "
                            + String.join(", ", missing)
                            + ". Set these environment variables (or use application-local.yml for local dev)."
            );
        }
    }
}
