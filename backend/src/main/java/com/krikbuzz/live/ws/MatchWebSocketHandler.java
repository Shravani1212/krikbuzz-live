package com.krikbuzz.live.ws;

import com.krikbuzz.live.match.repository.MatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

@Component
public class MatchWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(MatchWebSocketHandler.class);

    private final MatchHub matchHub;
    private final MatchRepository matchRepository;

    public MatchWebSocketHandler(MatchHub matchHub, MatchRepository matchRepository) {
        this.matchHub = matchHub;
        this.matchRepository = matchRepository;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        try {
            URI uri = session.getUri();
            if (uri == null) {
                closeBadData(session, "Missing WebSocket URI");
                return;
            }
            MultiValueMap<String, String> params = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
            String matchId = params.getFirst("matchId");
            if (matchId == null || matchId.isBlank()) {
                closeBadData(session, "Missing required query parameter: matchId");
                return;
            }
            matchId = matchId.trim();

            int since = 0;
            String sinceParam = params.getFirst("since");
            if (sinceParam != null && !sinceParam.isBlank()) {
                try {
                    since = Integer.parseInt(sinceParam.trim());
                } catch (NumberFormatException ex) {
                    closeBadData(session, "Invalid query parameter 'since': must be a non-negative integer");
                    return;
                }
                if (since < 0) {
                    closeBadData(session, "Invalid query parameter 'since': must be >= 0");
                    return;
                }
            }

            if (!matchRepository.existsById(matchId)) {
                closeBadData(session, "Unknown matchId: " + matchId);
                return;
            }

            matchHub.register(matchId, since, session);
        } catch (Exception ex) {
            log.warn("Error establishing WebSocket session {}: {}", session.getId(), ex.getMessage());
            closeBadData(session, "Unable to establish connection");
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        matchHub.unregister(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        matchHub.unregister(session.getId());
        try {
            if (session.isOpen()) {
                session.close(CloseStatus.SERVER_ERROR.withReason("Transport error"));
            }
        } catch (Exception ignored) {
            // Best effort cleanup
        }
    }

    private void closeBadData(WebSocketSession session, String reason) {
        try {
            if (session.isOpen()) {
                session.close(CloseStatus.BAD_DATA.withReason(reason));
            }
        } catch (Exception ignored) {
            // Best effort cleanup
        }
    }
}
