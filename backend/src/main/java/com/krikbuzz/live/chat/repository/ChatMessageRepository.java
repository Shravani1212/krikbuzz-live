package com.krikbuzz.live.chat.repository;

import com.krikbuzz.live.chat.entity.ChatMessage;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    @Query("""
            SELECT c.id AS id,
                   c.userId AS userId,
                   u.name AS userName,
                   c.text AS text,
                   c.createdAt AS createdAt
            FROM ChatMessage c
            JOIN User u ON u.id = c.userId
            WHERE c.matchId = :matchId
            ORDER BY c.createdAt DESC, c.id DESC
            """)
    List<ChatMessageView> findLatestByMatchId(@Param("matchId") String matchId, Pageable pageable);

    interface ChatMessageView {
        Long getId();
        UUID getUserId();
        String getUserName();
        String getText();
        Instant getCreatedAt();
    }
}
