package com.krikbuzz.live.ws;

/**
 * Cross-instance pub/sub bus used by MatchHub when running multiple WebSocket nodes (G1).
 * Disabled by default (app.redis.enabled=false) for single-node deployments.
 */
public interface MatchEventBus {

    /**
     * Publishes an already-serialized match event JSON to peer instances.
     * Implementations must never throw into callers.
     */
    void publish(String matchId, String json);

    /**
     * Unique identifier for this JVM node, used to ignore self-echoed pub/sub messages.
     */
    String instanceId();
}
