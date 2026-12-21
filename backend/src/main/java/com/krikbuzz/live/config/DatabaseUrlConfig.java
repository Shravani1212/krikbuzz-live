package com.krikbuzz.live.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import javax.sql.DataSource;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

@Configuration
public class DatabaseUrlConfig {

    @Bean
    @Primary
    public DataSource dataSource(AppProperties props) {
        AppProperties.Database db = props.database();
        ParsedDbConfig parsed = parse(db.url(), db.username(), db.password());
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(parsed.jdbcUrl());
        if (parsed.username() != null && !parsed.username().isBlank()) {
            config.setUsername(parsed.username());
        }
        if (parsed.password() != null) {
            config.setPassword(parsed.password());
        }
        config.setMaximumPoolSize(db.maxPoolSize());
        return new HikariDataSource(config);
    }

    static ParsedDbConfig parse(String rawUrl, String fallbackUser, String fallbackPass) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("app.database.url (DATABASE_URL) must be configured in application.yml");
        }
        String trimmed = rawUrl.trim();
        if (trimmed.startsWith("jdbc:")) {
            return new ParsedDbConfig(trimmed, fallbackUser, fallbackPass);
        }
        if (trimmed.startsWith("postgres://") || trimmed.startsWith("postgresql://")) {
            URI uri = URI.create(trimmed);
            String host = uri.getHost();
            int port = uri.getPort() > 0 ? uri.getPort() : 5432;
            String path = uri.getRawPath();
            String query = uri.getRawQuery();
            String jdbcUrl = "jdbc:postgresql://" + host + ":" + port + (path == null ? "" : path)
                    + (query == null || query.isBlank() ? "" : "?" + query);

            String user = fallbackUser;
            String pass = fallbackPass;
            String userInfo = uri.getRawUserInfo();
            if (userInfo != null && !userInfo.isBlank()) {
                int colon = userInfo.indexOf(':');
                if (colon >= 0) {
                    user = URLDecoder.decode(userInfo.substring(0, colon), StandardCharsets.UTF_8);
                    pass = URLDecoder.decode(userInfo.substring(colon + 1), StandardCharsets.UTF_8);
                } else {
                    user = URLDecoder.decode(userInfo, StandardCharsets.UTF_8);
                }
            }
            return new ParsedDbConfig(jdbcUrl, user, pass);
        }
        throw new IllegalArgumentException("Unsupported DATABASE_URL scheme: " + trimmed);
    }

    record ParsedDbConfig(String jdbcUrl, String username, String password) {}
}
