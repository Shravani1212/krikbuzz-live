package com.krikbuzz.live.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.live.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Redis Pub/Sub implementation of MatchEventBus for horizontal WebSocket fan-out across nodes.
 * Each node stamps outbound events with its own instanceId and skips self-echoes on receipt.
 */
@Component
@ConditionalOnProperty(name = "app.redis.enabled", havingValue = "true")
public class RedisMatchEventBus implements MatchEventBus, MessageListener {

    private static final Logger log = LoggerFactory.getLogger(RedisMatchEventBus.class);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final MatchHub matchHub;
    private final String channelPrefix;
    private final String instanceId;

    public RedisMatchEventBus(StringRedisTemplate redisTemplate,
                              ObjectMapper objectMapper,
                              MatchHub matchHub,
                              AppProperties props) {
        this(
                redisTemplate,
                objectMapper,
                matchHub,
                props.redis() != null ? props.redis().channelPrefix() : "krikbuzz:match:",
                UUID.randomUUID().toString()
        );
    }

    RedisMatchEventBus(StringRedisTemplate redisTemplate,
                       ObjectMapper objectMapper,
                       MatchHub matchHub,
                       String channelPrefix,
                       String instanceId) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.matchHub = matchHub;
        this.channelPrefix = (channelPrefix == null || channelPrefix.isBlank())
                ? "krikbuzz:match:"
                : channelPrefix;
        this.instanceId = instanceId;
        log.info("Redis Pub/Sub MatchEventBus enabled (instanceId={}, channelPrefix={})",
                this.instanceId, this.channelPrefix);
    }

    @Override
    public String instanceId() {
        return instanceId;
    }

    @Override
    public void publish(String matchId, String json) {
        try {
            String envelope = objectMapper.writeValueAsString(new EventEnvelope(instanceId, matchId, json));
            redisTemplate.convertAndSend(channelPrefix + matchId, envelope);
        } catch (Exception ex) {
            log.warn("Redis publish failed for match={} (local clients unaffected): {}", matchId, ex.getMessage());
        }
    }

    @Override
    public void onMessage(Message message, byte[] pattern) {
        try {
            String raw = new String(message.getBody(), StandardCharsets.UTF_8);
            EventEnvelope envelope = objectMapper.readValue(raw, EventEnvelope.class);
            if (envelope == null || envelope.matchId() == null || envelope.payload() == null) {
                log.warn("Ignoring incomplete Redis match event envelope");
                return;
            }
            // Originating node already delivered locally before publishing.
            if (instanceId.equals(envelope.originInstanceId())) {
                return;
            }
            matchHub.deliverLocal(envelope.matchId(), envelope.payload());
        } catch (Exception ex) {
            log.warn("Failed to process inbound Redis match event: {}", ex.getMessage());
        }
    }

    public record EventEnvelope(String originInstanceId, String matchId, String payload) {}
}
