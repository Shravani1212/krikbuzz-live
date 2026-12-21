CREATE TABLE users (
    id UUID PRIMARY KEY,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    name VARCHAR(120) NOT NULL,
    role VARCHAR(16) NOT NULL CHECK (role IN ('fan', 'admin')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE matches (
    id VARCHAR(64) PRIMARY KEY,
    title VARCHAR(200) NOT NULL,
    team_a VARCHAR(100) NOT NULL,
    team_b VARCHAR(100) NOT NULL,
    overs_per_innings INT NOT NULL CHECK (overs_per_innings > 0),
    status VARCHAR(20) NOT NULL CHECK (status IN ('LIVE', 'COMPLETED')),
    game_number INT NOT NULL DEFAULT 1,
    current_innings INT NOT NULL DEFAULT 1,
    current_over INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE balls (
    id BIGSERIAL PRIMARY KEY,
    match_id VARCHAR(64) NOT NULL REFERENCES matches(id) ON DELETE CASCADE,
    game_number INT NOT NULL DEFAULT 1,
    seq INT NOT NULL,
    innings INT NOT NULL CHECK (innings IN (1, 2)),
    over_number INT NOT NULL CHECK (over_number >= 0),
    ball_in_over INT NOT NULL CHECK (ball_in_over >= 0),
    batter VARCHAR(120) NOT NULL,
    bowler VARCHAR(120) NOT NULL,
    runs_batter INT NOT NULL DEFAULT 0 CHECK (runs_batter >= 0),
    extras INT NOT NULL DEFAULT 0 CHECK (extras >= 0),
    extra_type VARCHAR(16) NOT NULL DEFAULT 'NONE' CHECK (extra_type IN ('NONE', 'WIDE', 'NO_BALL')),
    is_legal BOOLEAN NOT NULL,
    is_wicket BOOLEAN NOT NULL DEFAULT FALSE,
    wicket_type VARCHAR(40),
    commentary TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_balls_match_seq UNIQUE (match_id, seq)
);

CREATE INDEX idx_balls_match_game_innings ON balls (match_id, game_number, innings, over_number);

CREATE TABLE predictions (
    id BIGSERIAL PRIMARY KEY,
    match_id VARCHAR(64) NOT NULL REFERENCES matches(id) ON DELETE CASCADE,
    game_number INT NOT NULL DEFAULT 1,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    innings INT NOT NULL CHECK (innings IN (1, 2)),
    over_number INT NOT NULL CHECK (over_number >= 0),
    bucket VARCHAR(10) NOT NULL CHECK (bucket IN ('0-5', '6-10', '11+')),
    points INT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_predictions_user_over UNIQUE (match_id, game_number, user_id, innings, over_number)
);

CREATE TABLE chat_messages (
    id BIGSERIAL PRIMARY KEY,
    match_id VARCHAR(64) NOT NULL REFERENCES matches(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    text TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_chat_match_created ON chat_messages (match_id, created_at DESC);

CREATE TABLE innings_summaries (
    id BIGSERIAL PRIMARY KEY,
    match_id VARCHAR(64) NOT NULL REFERENCES matches(id) ON DELETE CASCADE,
    game_number INT NOT NULL DEFAULT 1,
    innings INT NOT NULL CHECK (innings IN (1, 2)),
    summary TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_innings_summary UNIQUE (match_id, game_number, innings)
);
