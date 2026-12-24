package com.krikbuzz.live.match.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "matches")
public class Match {

    @Id
    @Column(length = 64)
    private String id;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(name = "team_a", nullable = false, length = 100)
    private String teamA;

    @Column(name = "team_b", nullable = false, length = 100)
    private String teamB;

    @Column(name = "overs_per_innings", nullable = false)
    private int oversPerInnings;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "game_number", nullable = false)
    private int gameNumber;

    @Column(name = "current_innings", nullable = false)
    private int currentInnings;

    @Column(name = "current_over", nullable = false)
    private int currentOver;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Match() {}

    public Match(String id, String title, String teamA, String teamB, int oversPerInnings,
                 String status, int gameNumber, int currentInnings, int currentOver, Instant createdAt) {
        this.id = id;
        this.title = title;
        this.teamA = teamA;
        this.teamB = teamB;
        this.oversPerInnings = oversPerInnings;
        this.status = status;
        this.gameNumber = gameNumber;
        this.currentInnings = currentInnings;
        this.currentOver = currentOver;
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public String getTeamA() { return teamA; }
    public String getTeamB() { return teamB; }
    public int getOversPerInnings() { return oversPerInnings; }
    public String getStatus() { return status; }
    public int getGameNumber() { return gameNumber; }
    public int getCurrentInnings() { return currentInnings; }
    public int getCurrentOver() { return currentOver; }
    public Instant getCreatedAt() { return createdAt; }

    public void setStatus(String status) { this.status = status; }
    public void setGameNumber(int gameNumber) { this.gameNumber = gameNumber; }
    public void setCurrentInnings(int currentInnings) { this.currentInnings = currentInnings; }
    public void setCurrentOver(int currentOver) { this.currentOver = currentOver; }
    public void setOversPerInnings(int oversPerInnings) { this.oversPerInnings = oversPerInnings; }
}
