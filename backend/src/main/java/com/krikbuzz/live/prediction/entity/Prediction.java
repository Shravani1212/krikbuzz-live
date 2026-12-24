package com.krikbuzz.live.prediction.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "predictions", uniqueConstraints = {
        @UniqueConstraint(
                name = "uq_predictions_user_over",
                columnNames = {"match_id", "game_number", "user_id", "innings", "over_number"}
        )
})
public class Prediction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(name = "game_number", nullable = false)
    private int gameNumber;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(nullable = false)
    private int innings;

    @Column(name = "over_number", nullable = false)
    private int overNumber;

    @Column(nullable = false, length = 10)
    private Bucket bucket;

    @Column
    private Integer points;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Prediction() {}

    public Prediction(String matchId, int gameNumber, UUID userId, int innings,
                      int overNumber, Bucket bucket, Instant createdAt) {
        this.matchId = matchId;
        this.gameNumber = gameNumber;
        this.userId = userId;
        this.innings = innings;
        this.overNumber = overNumber;
        this.bucket = bucket;
        this.createdAt = createdAt;
    }

    public Long getId() { return id; }
    public String getMatchId() { return matchId; }
    public int getGameNumber() { return gameNumber; }
    public UUID getUserId() { return userId; }
    public int getInnings() { return innings; }
    public int getOverNumber() { return overNumber; }
    public Bucket getBucket() { return bucket; }
    public Integer getPoints() { return points; }
    public Instant getCreatedAt() { return createdAt; }

    public void setPoints(Integer points) { this.points = points; }
}
