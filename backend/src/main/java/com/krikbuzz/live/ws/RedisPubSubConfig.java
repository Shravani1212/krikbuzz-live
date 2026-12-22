package com.krikbuzz.live.ws;

import com.krikbuzz.live.config.AppProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.net.URI;
import java.time.Duration;

/**
 * Configures Redis Pub/Sub only when app.redis.enabled=true.
 * Supports redis:// and rediss:// (TLS) connection URLs via REDIS_URL.
 */
@Configuration
@ConditionalOnProperty(name = "app.redis.enabled", havingValue = "true")
public class RedisPubSubConfig {

    @Bean
    public LettuceConnectionFactory redisConnectionFactory(AppProperties props) {
        String url = props.redis() != null ? props.redis().url() : "redis://localhost:6379";
        ParsedRedisUri parsed = parseRedisUri(url);

        RedisStandaloneConfiguration standalone = new RedisStandaloneConfiguration(parsed.host(), parsed.port());
        if (parsed.username() != null && !parsed.username().isBlank()) {
            standalone.setUsername(parsed.username());
        }
        if (parsed.password() != null && !parsed.password().isEmpty()) {
            standalone.setPassword(RedisPassword.of(parsed.password()));
        }

        LettuceClientConfiguration.LettuceClientConfigurationBuilder clientCfg =
                LettuceClientConfiguration.builder().commandTimeout(Duration.ofSeconds(3));
        if (parsed.useSsl()) {
            clientCfg.useSsl();
        }
        return new LettuceConnectionFactory(standalone, clientCfg.build());
    }

    @Bean
    public StringRedisTemplate stringRedisTemplate(LettuceConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(
            LettuceConnectionFactory connectionFactory,
            RedisMatchEventBus eventBus,
            AppProperties props) {
        String prefix = props.redis() != null ? props.redis().channelPrefix() : "krikbuzz:match:";
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        container.addMessageListener(eventBus, new PatternTopic(prefix + "*"));
        return container;
    }

    static ParsedRedisUri parseRedisUri(String rawUrl) {
        String normalized = (rawUrl == null || rawUrl.isBlank()) ? "redis://localhost:6379" : rawUrl.trim();
        URI uri = URI.create(normalized);
        String scheme = uri.getScheme() == null ? "redis" : uri.getScheme().toLowerCase();
        boolean useSsl = "rediss".equals(scheme);
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Invalid REDIS_URL: missing host");
        }
        int port = uri.getPort() > 0 ? uri.getPort() : 6379;
        String username = null;
        String password = null;
        String userInfo = uri.getUserInfo();
        if (userInfo != null && !userInfo.isEmpty()) {
            int sep = userInfo.indexOf(':');
            if (sep >= 0) {
                String u = userInfo.substring(0, sep);
                String p = userInfo.substring(sep + 1);
                username = u.isEmpty() ? null : u;
                password = p.isEmpty() ? null : p;
            } else {
                username = userInfo;
            }
        }
        return new ParsedRedisUri(host, port, username, password, useSsl);
    }

    record ParsedRedisUri(String host, int port, String username, String password, boolean useSsl) {}
}
