package com.krikbuzz.live.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseUrlConfigTest {

    @Test
    void convertsRenderPostgresUrlToJdbc() {
        var parsed = DatabaseUrlConfig.parse(
                "postgres://myuser:s3cr%40t@dpg-123.render.com:5432/krikbuzz?sslmode=require",
                "fallback",
                "fallback"
        );
        assertEquals("jdbc:postgresql://dpg-123.render.com:5432/krikbuzz?sslmode=require", parsed.jdbcUrl());
        assertEquals("myuser", parsed.username());
        assertEquals("s3cr@t", parsed.password());
    }

    @Test
    void convertsPostgresqlSchemeWithoutPort() {
        var parsed = DatabaseUrlConfig.parse(
                "postgresql://user:pass@db.example.com/appdb",
                "fallback",
                "fallback"
        );
        assertEquals("jdbc:postgresql://db.example.com:5432/appdb", parsed.jdbcUrl());
        assertEquals("user", parsed.username());
        assertEquals("pass", parsed.password());
    }

    @Test
    void passesJdbcUrlThroughWithFallbacks() {
        var parsed = DatabaseUrlConfig.parse(
                "jdbc:postgresql://localhost:5432/krikbuzz",
                "postgres",
                "secret"
        );
        assertEquals("jdbc:postgresql://localhost:5432/krikbuzz", parsed.jdbcUrl());
        assertEquals("postgres", parsed.username());
        assertEquals("secret", parsed.password());
    }

    @Test
    void rejectsBlankUrl() {
        assertThrows(IllegalArgumentException.class,
                () -> DatabaseUrlConfig.parse("   ", "postgres", "secret"));
    }
}
