package com.krikbuzz.live.config;

import com.krikbuzz.live.auth.entity.Role;
import com.krikbuzz.live.auth.entity.User;
import com.krikbuzz.live.auth.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AdminSeederTest {

    private UserRepository userRepository;
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = new BCryptPasswordEncoder();
    }

    private AppProperties props(String adminEmail, String adminPassword) {
        return new AppProperties(
                new AppProperties.Database("jdbc:postgresql://localhost:5432/krikbuzz", "postgres", "", 5),
                new AppProperties.Security("test-only-not-a-real-secret-key-0123456789abcdef", 3600, adminEmail, adminPassword),
                new AppProperties.Cors("http://localhost:5173"),
                new AppProperties.Gemini("", "gemini-2.0-flash", 10),
                null,
                null,
                null
        );
    }

    @Test
    void createsNewAdminAndDemotesPreviousAdminWhenEmailChanges() {
        User oldAdmin = new User(
                UUID.randomUUID(), "old@example.test", passwordEncoder.encode("oldpass"),
                "Admin", Role.ADMIN, Instant.now()
        );
        when(userRepository.findByRole(Role.ADMIN)).thenReturn(List.of(oldAdmin));
        when(userRepository.findByEmailIgnoreCase("new@example.test")).thenReturn(Optional.empty());

        new AdminSeeder(userRepository, passwordEncoder, props("new@example.test", "newpass123")).run(null);

        assertEquals(Role.FAN, oldAdmin.getRole());
        verify(userRepository).save(oldAdmin);

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository, times(2)).save(saved.capture());
        User created = saved.getAllValues().stream()
                .filter(u -> "new@example.test".equals(u.getEmail()))
                .findFirst()
                .orElseThrow();
        assertEquals(Role.ADMIN, created.getRole());
        assertTrue(passwordEncoder.matches("newpass123", created.getPasswordHash()));
    }

    @Test
    void promotesExistingFanAndUpdatesPasswordWhenEmailMatches() {
        User existing = new User(
                UUID.randomUUID(), "target@example.test", passwordEncoder.encode("old-pw"),
                "User", Role.FAN, Instant.now()
        );
        when(userRepository.findByRole(Role.ADMIN)).thenReturn(List.of());
        when(userRepository.findByEmailIgnoreCase("target@example.test")).thenReturn(Optional.of(existing));

        new AdminSeeder(userRepository, passwordEncoder, props("target@example.test", "fresh-pw-123")).run(null);

        assertEquals(Role.ADMIN, existing.getRole());
        assertTrue(passwordEncoder.matches("fresh-pw-123", existing.getPasswordHash()));
        verify(userRepository).save(existing);
    }

    @Test
    void idempotentWhenAdminAlreadyMatchesRoleAndPassword() {
        User existing = new User(
                UUID.randomUUID(), "admin@example.test", passwordEncoder.encode("same-pw"),
                "Admin", Role.ADMIN, Instant.now()
        );
        when(userRepository.findByRole(Role.ADMIN)).thenReturn(List.of(existing));
        when(userRepository.findByEmailIgnoreCase("admin@example.test")).thenReturn(Optional.of(existing));

        new AdminSeeder(userRepository, passwordEncoder, props("admin@example.test", "same-pw")).run(null);

        assertEquals(Role.ADMIN, existing.getRole());
        verify(userRepository, never()).save(any());
    }

    @Test
    void doesNothingWhenAdminCredentialsBlank() {
        new AdminSeeder(userRepository, passwordEncoder, props("", "")).run(null);
        verifyNoInteractions(userRepository);
    }
}
