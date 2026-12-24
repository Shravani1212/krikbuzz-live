package com.krikbuzz.live.match.entity;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "balls", uniqueConstraints = {
        @UniqueConstraint(name = "uq_balls_match_seq", columnNames = {"match_id", "seq"})
})
public class Ball {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "match_id", nullable = false, length = 64)
    private String matchId;

    @Column(name = "game_number", nullable = false)
    private int gameNumber;

    @Column(nullable = false)
    private int seq;

    @Column(nullable = false)
    private int innings;

    @Column(name = "over_number", nullable = false)
    private int overNumber;

    @Column(name = "ball_in_over", nullable = false)
    private int ballInOver;

    @Column(nullable = false, length = 120)
    private String batter;

    @Column(nullable = false, length = 120)
    private String bowler;

    @Column(name = "runs_batter", nullable = false)
    private int runsBatter;

    @Column(nullable = false)
    private int extras;

    @Enumerated(EnumType.STRING)
    @Column(name = "extra_type", nullable = false, length = 16)
    private ExtraType extraType;

    @Column(name = "is_legal", nullable = false)
    private boolean legal;

    @Column(name = "is_wicket", nullable = false)
    private boolean wicket;

    @Column(name = "wicket_type", length = 40)
    private String wicketType;

    @Column(columnDefinition = "TEXT")
    private String commentary;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Ball() {}

    public Ball(String matchId, int gameNumber, int seq, int innings, int overNumber, int ballInOver,
                String batter, String bowler, int runsBatter, int extras, ExtraType extraType,
                boolean legal, boolean wicket, String wicketType, String commentary, Instant createdAt) {
        this.matchId = matchId;
        this.gameNumber = gameNumber;
        this.seq = seq;
        this.innings = innings;
        this.overNumber = overNumber;
        this.ballInOver = ballInOver;
        this.batter = batter;
        this.bowler = bowler;
        this.runsBatter = runsBatter;
        this.extras = extras;
        this.extraType = extraType;
        this.legal = legal;
        this.wicket = wicket;
        this.wicketType = wicketType;
        this.commentary = commentary;
        this.createdAt = createdAt;
    }

    public int totalRuns() {
        return runsBatter + extras;
    }

    public Long getId() { return id; }
    public String getMatchId() { return matchId; }
    public int getGameNumber() { return gameNumber; }
    public int getSeq() { return seq; }
    public int getInnings() { return innings; }
    public int getOverNumber() { return overNumber; }
    public int getBallInOver() { return ballInOver; }
    public String getBatter() { return batter; }
    public String getBowler() { return bowler; }
    public int getRunsBatter() { return runsBatter; }
    public int getExtras() { return extras; }
    public ExtraType getExtraType() { return extraType; }
    public boolean isLegal() { return legal; }
    public boolean isWicket() { return wicket; }
    public String getWicketType() { return wicketType; }
    public String getCommentary() { return commentary; }
    public Instant getCreatedAt() { return createdAt; }

    public void setCommentary(String commentary) { this.commentary = commentary; }
}
