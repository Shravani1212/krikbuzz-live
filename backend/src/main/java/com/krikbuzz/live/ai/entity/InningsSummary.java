package com.krikbuzz.live.ai.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "innings_summaries", uniqueConstraints = {
        @UniqueConstraint(name = "uq_innings_summary", columnNames = {"match_id", "game_number", "innings"})
})
public class InningsSummary {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(name = "game_number", nullable = false)
    private int gameNumber;

    @Column(nullable = false)
    private int innings;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String summary;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected InningsSummary() {}

    public InningsSummary(String matchId, int gameNumber, int innings, String summary, Instant createdAt) {
        this.matchId = matchId;
        this.gameNumber = gameNumber;
        this.innings = innings;
        this.summary = summary;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getMatchId() { return matchId; }
    public int getGameNumber() { return gameNumber; }
    public int getInnings() { return innings; }
    public String getSummary() { return summary; }
    public Instant getCreatedAt() { return createdAt; }
}
