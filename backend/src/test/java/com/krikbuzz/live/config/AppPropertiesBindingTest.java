package com.krikbuzz.live.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.junit.jupiter.api.Assertions.*;

class AppPropertiesBindingTest {

    @Configuration
    @EnableConfigurationProperties(AppProperties.class)
    static class TestConfig {}

    @Test
    void bindsNestedDatabaseRecordWithOverloadedConstructor() {
        new ApplicationContextRunner()
                .withUserConfiguration(TestConfig.class)
                .withPropertyValues(
                        "app.database.url=jdbc:postgresql://localhost:5432/krikbuzz",
                        "app.database.username=postgres",
                        "app.database.password=secret",
                        "app.database.max-pool-size=15",
                        "app.database.min-idle=5",
                        "app.database.connection-timeout-ms=5000",
                        "app.database.idle-timeout-ms=300000",
                        "app.database.max-lifetime-ms=1200000",
                        "app.database.leak-detection-threshold-ms=10000",
                        "app.security.jwt-secret=12345678901234567890123456789012",
                        "app.security.jwt-expiration-seconds=3600",
                        "app.cors.allowed-origins=http://localhost:5173",
                        "app.gemini.model=gemini-2.0-flash",
                        "app.simulator.enabled=true",
                        "app.simulator.ball-interval-ms=2000",
                        "app.simulator.initial-delay-ms=1500",
                        "app.simulator.overs-per-innings=20",
                        "app.simulator.demo-match.id=demo",
                        "app.websocket.send-time-limit-ms=5000"
                )
                .run(ctx -> {
                    assertNull(ctx.getStartupFailure());
                    AppProperties props = ctx.getBean(AppProperties.class);
                    assertNotNull(props.database());
                    assertEquals("jdbc:postgresql://localhost:5432/krikbuzz", props.database().url());
                    assertEquals(15, props.database().maxPoolSize());
                    assertEquals(5, props.database().minIdle());
                    assertEquals(10000L, props.database().leakDetectionThresholdMs());
                });
    }
}
