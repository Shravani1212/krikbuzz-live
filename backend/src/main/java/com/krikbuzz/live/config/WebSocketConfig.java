package com.krikbuzz.live.config;

import com.krikbuzz.live.ws.MatchWebSocketHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final MatchWebSocketHandler matchWebSocketHandler;
    private final AppProperties props;

    public WebSocketConfig(MatchWebSocketHandler matchWebSocketHandler, AppProperties props) {
        this.matchWebSocketHandler = matchWebSocketHandler;
        this.props = props;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        String[] origins = props.cors().originList().toArray(String[]::new);
        registry.addHandler(matchWebSocketHandler, "/ws")
                .setAllowedOrigins(origins);
    }
}
