# Krikbuzz Live — Architecture

## 1. System Diagram

```mermaid
flowchart LR
    Client["React + Vite + TS PWA (Vercel)"]
    API["Spring Boot REST API (Render)"]
    WS["MatchHub WebSocket (/ws)"]
    Sim["BallSimulator (fixed-rate)"]
    Snap["MatchSnapshotStore (cached JSON + ETag)"]
    Pool["HikariCP + ReplayConnectionGuard"]
    PG[("PostgreSQL + Flyway")]
    Exec["Async Executors (scoring / commentary)"]
    LLM["TaskRoutingLlmClient (Groq models -> Gemini)"]
    Redis[("Redis Pub/Sub (optional G1)")]

    Client -->|"REST (JSON + gzip)"| API
    Client <-->|"WS /ws?matchId=&since="| WS
    API --> Snap
    API --> Pool --> PG
    Sim -->|"commit ball"| PG
    Sim -->|"1. update snapshot"| Snap
    Sim -->|"2. broadcast FIRST"| WS
    Sim -->|"3. off-path scoring/commentary/summary"| Exec
    Exec --> PG
    Exec --> WS
    Exec --> LLM
    API -->|"Ask & Moderation"| LLM
    WS -->|"500-ball cache / keyset SQL"| Pool
    WS -.->|"REDIS_ENABLED=true"| Redis
```

### Live Delivery Path (Non-Blocking)
1. `BallSimulator` acquires the per-match lock, increments the in-memory `seq` counter (initialized from `max(seq)` at startup, backed by `UNIQUE(match_id, seq)`), and commits the delivery to PostgreSQL.
2. Immediately updates `MatchSnapshotStore` (so `GET /api/matches` returns cached JSON with `ETag` and never waits on SQL under bursts).
3. Serializes the `"ball"` payload **once** (with `createdTs` and post-commit `serverTs`) and hands the exact same string to `MatchHub`, which dispatches asynchronously on Java 21 virtual threads (`wsSendExecutor`).
4. Off the broadcast path:
   - `scoringExecutor` scores completed-over predictions and broadcasts `{"type":"leaderboard", ...}` (and triggers optional retention pruning on game rollover).
   - `commentaryExecutor` (bounded queue, cap `64`) generates AI/template commentary and broadcasts `{"type":"commentary", ...}`, and generates the 3-highlight innings summary (`{"type":"innings_summary", ...}`) when an innings ends.

---

## 2. Backend Package Structure (Feature + Layer)

Each domain package is split into clean Java/Spring layers (`controller`, `service`, `repository`, `entity`, `dto`, plus `security`, `client`, `quota`, and `exception`):

```text
com.krikbuzz.live/
├── auth/        controller, service, security (JwtAuthFilter), repository, entity, dto
├── match/       controller, service (MatchService, ScoreboardService, MatchSnapshotStore), repository, entity, dto
├── prediction/  controller, service, repository, entity, dto
├── chat/        controller, service (ChatService, ChatRateLimiter), repository, entity, dto
├── simulator/   controller, service (BallSimulator, SimulatorScheduler, BallRetentionService)
├── ai/          controller, service, repository, entity, dto, client (Groq/Gemini/routing), quota (LlmBudget/ModelQuotaRegistry)
├── common/      controller (HealthController), dto (ErrorResponse), exception (ApiException, GlobalExceptionHandler)
├── ws/          MatchHub, MatchWebSocketHandler, MatchEventBus, RedisMatchEventBus, RedisPubSubConfig
└── config/      AppProperties, SecurityConfig, SecurityPropertiesValidator, AdminSeeder, DemoMatchSeeder, AsyncConfig, DatabaseUrlConfig, ReplayConnectionGuard, RequestBodySizeLimitFilter, WebSocketConfig
```

---

## 3. Data Model (`V1__init.sql`)

| Table | Purpose | Key Constraints & Indexes |
|---|---|---|
| `users` | Registered fans and the authoritative seeded admin | `PK(id UUID)`, `UNIQUE(email)`, `CHECK (role IN ('fan', 'admin'))` |
| `matches` | Match metadata and active game/innings/over state | `PK(id VARCHAR(64))`, `CHECK (overs_per_innings > 0)`, `CHECK (status IN ('LIVE', 'COMPLETED'))` |
| `balls` | Append-only ball-by-ball log across looping games | `PK(id BIGSERIAL)`, `FK(match_id)`, `CONSTRAINT uq_balls_match_seq UNIQUE (match_id, seq)`, `INDEX idx_balls_match_game_innings (match_id, game_number, innings, over_number)`, `CHECK (innings IN (1, 2))`, `CHECK (extra_type IN ('NONE', 'WIDE', 'NO_BALL'))` |
| `predictions` | One run-bucket prediction per fan per over per game | `PK(id BIGSERIAL)`, `FK(match_id)`, `FK(user_id)`, `CONSTRAINT uq_predictions_user_over UNIQUE (match_id, game_number, user_id, innings, over_number)`, `CHECK (bucket IN ('0-5', '6-10', '11+'))` |
| `chat_messages` | Moderated fan chat history | `PK(id BIGSERIAL)`, `FK(match_id)`, `FK(user_id)`, `INDEX idx_chat_match_created (match_id, created_at DESC)` |
| `innings_summaries` | 3-highlight summaries per completed innings | `PK(id BIGSERIAL)`, `FK(match_id)`, `CONSTRAINT uq_innings_summary UNIQUE (match_id, game_number, innings)` |

### Derived State Rules
- **Overs & Run Rate:** Derived exclusively from stored `balls` (`is_legal = true` only; wides and no-balls add runs but do not increment legal balls). Formatted as `floor(legal/6).(legal%6)`.
- **Game Rollover:** When a `demo` match finishes, `game_number` increments for the new match while `seq` stays strictly increasing across the entire match history.
- **Over Numbering:** `0`-indexed internally and in API payloads (`over: 0` = human "Over 1"). Ask parses human ordinals ("1st over", "over 5") to `0`-indexed queries and replies using human labels.

---

## 3. WebSocket Hub & Reconnect Replay (`MatchHub.java`)

Every WebSocket session transitions through a strict per-session lock: **`REPLAYING` → `LIVE`**:
1. Register the session in `REPLAYING` so concurrent live balls queue inside a bounded per-session buffer (`WS_MAX_SESSION_BUFFER_SIZE`, default `500`).
2. Replay missed balls (`seq > since`):
   - Serves from the in-memory `500`-ball `ReplayCache` when possible.
   - Falls back to keyset-paged PostgreSQL queries (`WS_REPLAY_PAGE_SIZE=500`) guarded by `ReplayConnectionGuard` so cold replays never exhaust HikariCP connections.
3. Flush buffered live messages, dropping any `"ball"` with `seq <= lastSentSeq`. Non-`"ball"` messages (`commentary`, `chat`, `leaderboard`, `innings_summary`) pass through without `seq` filtering.
4. Transition to `LIVE` and keep dropping any `"ball"` with `seq <= lastSentSeq`.

**Slow-client protection:** Each session is wrapped in `ConcurrentWebSocketSessionDecorator` (`WS_SEND_TIME_LIMIT_MS=5000`, `WS_SEND_BUFFER_SIZE_BYTES=65536`). Sessions that exceed send timeout, buffer cap, or disconnect are evicted immediately so one slow phone never stalls other fans.

---

## 4. AI Grounding & Quota Architecture

| Component | Responsibility |
|---|---|
| `AskService` | Routes questions to 18 whitelisted SQL tools (`current_score`, `top_scorer`, `top_wicket_taker`, `boundary_count`, `runs_in_over`, `extras_total`, `run_rate`, `wickets_fallen`, `last_n_balls`, `batter_runs`, `bowler_figures`, `fall_of_wickets`, `current_partnership`, `overs_bowled`, `balls_remaining`, `target_and_required_rate`, `highest_over`, `dot_balls`). Keyword router acts as fallback; out-of-scope/injection attempts return a digit-free refusal. 3s cache keyed by `(matchId, normalizedQuestion, lastSeq)`. |
| `GroundingValidator` | Rejects any LLM output containing numbers or proper names absent from the verified tool/ball JSON, falling back to deterministic templates. |
| `CommentaryService` | Async only. Prompts for `<= 18` words; trims 26–35 word replies at the last decimal-safe sentence boundary within 25 words. Eligible only for wickets and sixes (fours only when daily remaining `> 80%`), only when clients `> 0`, capped at `25/day`. |
| `InningsSummaryService` | Computes SQL facts on innings end, validates 3 highlights against facts, capped at `6/day`. |
| `ModerationService` | Fast local regex/leetspeak/PII check → skips LLM for `< 4` chars or emoji-only → 10-min normalized verdict cache → LLM JSON classification (fails open to local check on timeout/error). |
| `LlmBudget` & `ModelQuotaRegistry` | Rolling 60s budget (`9/min` total, `5/min` reserved for moderation+Ask, `4/min` commentary), daily reserve (`60%` reserved for moderation+Ask), header-based per-model remaining gauge (`x-ratelimit-remaining-requests`), RPD (`+5s`) vs RPM (`>=10s`) cooldown parsing, and per-task model routing (`TaskRoutingLlmClient`). |

---

## 5. Key Trade-offs

| Decision | Trade-off Chosen | Why |
|---|---|---|
| **Native `TextWebSocketHandler` over STOMP** | Slightly more manual session/replay code | Matches `/ws?matchId=&since=` contract exactly, lets us serialize once per ball, and gives direct control over `REPLAYING -> LIVE` locking and slow-client eviction. |
| **`-XX:TieredStopAtLevel=1 -XX:+UseSerialGC` in Dockerfile** | Slightly higher steady-state `stepMs` tail (`p95 12ms -> 36ms`, still `< 200ms`) | Cuts Render free-tier cold startup by **~41%** (`11.4s -> 6.8s`) and lowers RAM/CPU overhead. |
| **In-memory `MatchSnapshotStore` + `ReplayCache`** | Small memory footprint per match + 5s safety SQL refresh | Keeps `GET /api/matches` at `< 5 ms` p95 under 100-concurrent bursts and keeps hot WS reconnects off Postgres. |
| **In-memory `LlmBudget` & `ChatRateLimiter`** | Per-instance state (resets on restart; Groq headers re-sync daily gauge) | Zero external Redis dependency required for single-node Render free tier; `RedisMatchEventBus` is opt-in for multi-node scaling (`G1`). |
| **Moderation fails open to local check on LLM failure** | Subtle edge-case abuse could pass if both Groq and Gemini are down | Keeps live fan chat available during provider outages while the local leetspeak/slur/threat/PII filter still blocks obvious abuse. |
| **Deferring ambient video (`preload="none"`) & latest-50 feed cap** | Background video starts ~1.2s after load; older balls stay hidden from DOM | Preserves Mobile Lighthouse **Accessibility 100/100**, FCP `1.8s`, LCP `2.5s`, CLS `0`, and smooth scrolling. |

---

## 6. Scaling to 100,000 Fans

A single WebSocket node breaks first on open file descriptors, per-connection buffer RAM, fan-out CPU, and outbound bandwidth.
- **Horizontal WS tier:** Run multiple stateless WS nodes behind sticky load balancing, enabled with `REDIS_ENABLED=true` (`RedisMatchEventBus` — already implemented and unit-tested).
- **Single writer per match + shared seq:** Keep one simulator/ingest writer publishing once to Redis Pub/Sub; WS nodes fan out only to local sockets and ignore self-echoes.
- **Database off the live path:** Serve hot replays from Redis sorted sets / in-memory ring buffers; route cold deep replays to Postgres read replicas.
- **Static assets on CDN:** Already hosted on Vercel; keep media/images compressed and immutable.
