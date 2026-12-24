package com.krikbuzz.live.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.auth.service.JwtService;
import com.krikbuzz.live.auth.entity.Role;
import com.krikbuzz.live.auth.entity.User;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.socket.server.support.OriginHandshakeInterceptor;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SecurityHardeningTest {

    private AppProperties propsWith(String jwtSecret, String adminEmail, String adminPassword) {
        return new AppProperties(
                new AppProperties.Database("jdbc:postgresql://localhost:5432/krikbuzz", "postgres", "", 5),
                new AppProperties.Security(jwtSecret, 3600, adminEmail, adminPassword),
                new AppProperties.Cors("http://localhost:5173"),
                new AppProperties.Gemini("", "gemini-2.0-flash", 10),
                null,
                null,
                null
        );
    }

    private AppProperties propsWith(String jwtSecret, String adminPassword) {
        return propsWith(jwtSecret, "admin@example.test", adminPassword);
    }

    @Test
    void validatorFailsFastOutsideLocalAndTestWhenSecretsMissing() {
        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> SecurityPropertiesValidator.validate(propsWith("", "", ""), new String[]{"prod"})
        );
        assertTrue(ex.getMessage().contains("JWT_SECRET"));
        assertTrue(ex.getMessage().contains("ADMIN_EMAIL"));
        assertTrue(ex.getMessage().contains("ADMIN_PASSWORD"));
    }

    @Test
    void validatorAllowsMissingSecretsInLocalAndTestProfiles() {
        assertDoesNotThrow(() -> SecurityPropertiesValidator.validate(propsWith("", "", ""), new String[]{"local"}));
        assertDoesNotThrow(() -> SecurityPropertiesValidator.validate(propsWith("", "", ""), new String[]{"test"}));
    }

    @Test
    void validatorRejectsShortJwtSecretOutsideLocalAndTest() {
        assertThrows(
                IllegalStateException.class,
                () -> SecurityPropertiesValidator.validate(propsWith("short-secret", "strong-admin-pass"), new String[]{})
        );
    }

    @Test
    void jwtParserRejectsExpiredToken() {
        String secret = "test-only-not-a-real-secret-key-0123456789abcdef";
        JwtService jwtService = new JwtService(propsWith(secret, "pw"));
        String expired = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("email", "fan@example.test")
                .claim("name", "Fan")
                .claim("role", Role.FAN.getValue())
                .issuedAt(Date.from(Instant.now().minusSeconds(3600)))
                .expiration(Date.from(Instant.now().minusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();
        assertThrows(ExpiredJwtException.class, () -> jwtService.parseToken(expired));
    }

    @Test
    void requestBodySizeLimitRejectsOversizedPayloadWith413() throws Exception {
        RequestBodySizeLimitFilter filter = new RequestBodySizeLimitFilter(new ObjectMapper(), 1024);
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/matches/demo/chat");
        req.setContent(new byte[2048]);
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(req, res, chain);
        assertEquals(413, res.getStatus());
        assertTrue(res.getContentAsString().contains("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void webSocketOriginInterceptorAllowsMissingOriginAndBlocksUnknownOrigin() throws Exception {
        OriginHandshakeInterceptor interceptor = new OriginHandshakeInterceptor(List.of("http://localhost:5173"));

        // No Origin header (e.g., CLI / Node ws client)
        MockHttpServletRequest noOriginReq = new MockHttpServletRequest("GET", "/ws");
        MockHttpServletResponse noOriginRes = new MockHttpServletResponse();
        assertTrue(interceptor.beforeHandshake(
                new org.springframework.http.server.ServletServerHttpRequest(noOriginReq),
                new org.springframework.http.server.ServletServerHttpResponse(noOriginRes),
                null,
                new java.util.HashMap<>()
        ));

        // Disallowed Origin header
        MockHttpServletRequest badOriginReq = new MockHttpServletRequest("GET", "/ws");
        badOriginReq.addHeader("Origin", "https://evil.example");
        MockHttpServletResponse badOriginRes = new MockHttpServletResponse();
        assertFalse(interceptor.beforeHandshake(
                new org.springframework.http.server.ServletServerHttpRequest(badOriginReq),
                new org.springframework.http.server.ServletServerHttpResponse(badOriginRes),
                null,
                new java.util.HashMap<>()
        ));
    }
}
