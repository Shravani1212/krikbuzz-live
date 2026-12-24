package com.krikbuzz.live.ws;

import com.krikbuzz.live.match.repository.MatchRepository;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.net.URI;

import static org.mockito.Mockito.*;

class MatchWebSocketHandlerTest {

    private WebSocketSession sessionWithUri(String id, String uri) {
        WebSocketSession session = mock(WebSocketSession.class);
        when(session.getId()).thenReturn(id);
        when(session.getUri()).thenReturn(URI.create(uri));
        when(session.isOpen()).thenReturn(true);
        return session;
    }

    @Test
    void closesOnMissingMatchId() throws Exception {
        MatchHub hub = mock(MatchHub.class);
        MatchRepository matches = mock(MatchRepository.class);
        MatchWebSocketHandler handler = new MatchWebSocketHandler(hub, matches);

        WebSocketSession session = sessionWithUri("s1", "ws://localhost:8081/ws?since=0");
        handler.afterConnectionEstablished(session);

        verify(session).close(argThat(s -> s.getCode() == CloseStatus.BAD_DATA.getCode()));
        verifyNoInteractions(hub);
    }

    @Test
    void closesOnInvalidSince() throws Exception {
        MatchHub hub = mock(MatchHub.class);
        MatchRepository matches = mock(MatchRepository.class);
        MatchWebSocketHandler handler = new MatchWebSocketHandler(hub, matches);

        WebSocketSession neg = sessionWithUri("s2", "ws://localhost:8081/ws?matchId=demo&since=-1");
        handler.afterConnectionEstablished(neg);
        verify(neg).close(argThat(s -> s.getCode() == CloseStatus.BAD_DATA.getCode()));

        WebSocketSession nan = sessionWithUri("s3", "ws://localhost:8081/ws?matchId=demo&since=abc");
        handler.afterConnectionEstablished(nan);
        verify(nan).close(argThat(s -> s.getCode() == CloseStatus.BAD_DATA.getCode()));
        verifyNoInteractions(hub);
    }

    @Test
    void closesOnUnknownMatchId() throws Exception {
        MatchHub hub = mock(MatchHub.class);
        MatchRepository matches = mock(MatchRepository.class);
        when(matches.existsById("nope")).thenReturn(false);
        MatchWebSocketHandler handler = new MatchWebSocketHandler(hub, matches);

        WebSocketSession session = sessionWithUri("s4", "ws://localhost:8081/ws?matchId=nope&since=0");
        handler.afterConnectionEstablished(session);

        verify(session).close(argThat(s -> s.getCode() == CloseStatus.BAD_DATA.getCode()));
        verifyNoInteractions(hub);
    }

    @Test
    void registersValidAnonymousConnection() throws Exception {
        MatchHub hub = mock(MatchHub.class);
        MatchRepository matches = mock(MatchRepository.class);
        when(matches.existsById("demo")).thenReturn(true);
        MatchWebSocketHandler handler = new MatchWebSocketHandler(hub, matches);

        WebSocketSession session = sessionWithUri("s5", "ws://localhost:8081/ws?matchId=demo&since=7");
        handler.afterConnectionEstablished(session);

        verify(hub).register("demo", 7, session);
        verify(session, never()).close(any());
    }
}
