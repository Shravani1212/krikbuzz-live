# Krikbuzz Live

A real-time cricket match centre built for mobile and desktop fans: ball-by-ball live scores over WebSocket with gap-free reconnect replay, next-over predictions with a live leaderboard, rate-limited & AI-moderated fan chat, async AI commentary, grounded AI innings summaries, and a grounded **Ask the Match** Q&A chatbot — installable as an offline-capable PWA.

See **[ARCHITECTURE.md](ARCHITECTURE.md)** for the system diagram, data model, grounding/quota design, and key trade-offs. Environment variable templates live in **[.env.example](.env.example)**, **[backend/.env.example](backend/.env.example)**, and **[frontend/.env.example](frontend/.env.example)**.

---

## Feature Status

| Requirement | Status | Live Verification |
|---|---|---|
| **M1** Auth & roles (`fan` / `admin`) | Done | Signup ignores `role`; BCrypt + JWT; `POST /simulate` returns `401` / `403` / `200` on Render |
| **M2** Live feed & derived scoreboard | Done | Strict `seq` (`UNIQUE(match_id, seq)`); legal-balls-only overs; gzip keyset-paged `/balls` (`34,145+` balls live) |
| **M3** Realtime WebSocket + replay | Done | Live 50-client Render test: **`p50=160.5 ms`**, **`p95=421.5 ms`**, fan-out **`p50=30 ms / p95=775 ms`**, `0` gaps/dupes/errors; `10/10` reconnects contiguous |
| **M4** Predictions & leaderboard | Done | Transactional lock (wide counts as started); DB unique constraint (`409`); 10/3/0 scoring; live WS leaderboard |
| **M5** Fan chat | Done | Realtime WS chat; 5 msgs / 10 s (`429` + `Retry-After`); local + AI moderation (`422`); short/emoji skip + 10-min cache |
| **M6** AI commentary & Ask the Match | Done | Async commentary (never blocks feed); 18 whitelisted SQL tools + grounding validator + keyword fallback + refusal + 3 s cache; RPD/RPM daily reserve (`25/25` commentary, `6/6` summary proven live) |
| **M7** Product quality & accessibility | Done | Mobile-first UI, light/dark glassmorphism, cold-start waking-up banner (`> 3 s`), latest-50 fetch, ARIA tabs, 5 s throttled `aria-live`, **Lighthouse Accessibility `100/100`**, `0` overflow at `375 / 768 / 1440 px` |
| **G1** Multi-instance WS (Redis Pub/Sub) | Done | Opt-in via `REDIS_ENABLED=true` (`RedisMatchEventBus` + `docker-compose.yml` 2-node demo) |
| **G2** AI innings summary (3 highlights) | Done | Async, SQL-grounded, unique per `(match, game, innings)`, live `innings_summary` WS event |
| **Bonus** PWA offline scorecard | Done | `vite-plugin-pwa` service worker + offline snapshot banner (never caches auth tokens/writes) |
| **Bonus** Wicket push alerts | Done | Opt-in browser/SW notifications (`useWicketAlerts`) |
| **Bonus** Voice Ask | Done | Web Speech API voice input + answer read-aloud (`AskChatbotWidget`) |

---

## Test Logins

- **Fan account:** Use **Sign up** in the live UI with any email and password (`>= 6` chars) — new accounts always receive role `fan` (any `role` field in the request body is ignored).
- **Admin account:** Provisioned authoritatively on startup from `ADMIN_EMAIL` and `ADMIN_PASSWORD` (`AdminSeeder`). No real admin credentials are committed in this repo — supply them via Render environment variables or the gitignored `application-local.yml`.
- **Anonymous viewing:** Live scoreboard, ball feed, leaderboard, chat history, innings summaries, and Ask work without signing in.

---

## Architecture

```text
                        ┌────────────────────────────────────┐
                        │   React + Vite + TS + Tailwind     │
                        │  (Vercel · Night Match PWA Shell)  │
                        │  REST (fetch)    WS (/ws?since=)   │
                        └────────┬───────────────────▲───────┘
                                 │                   │
                                 ▼                   │
┌────────────────────────────────────────────────────────────────────────────┐
│                   Spring Boot 3.3.5 (Java 21 · Render)                     │
│                                                                            │
│  ┌─────────────────────┐   ┌────────────────────────────────────────────┐  │
│  │  REST Controllers   │   │  MatchHub (native TextWebSocketHandler)    │  │
│  │  - /api/health      │   │  - ReplayCache (last 500 balls/match)      │  │
│  │  - /api/time        │   │  - Keyset-paged SQL fallback (500/page)    │  │
│  │  - /api/auth/*      │   │  - Per-session REPLAYING -> LIVE lock      │  │
│  │  - /api/matches/*   │   │  - Virtual-thread async per-session sends  │  │
│  │    (/balls streamed │   │  - ConcurrentWebSocketSessionDecorator     │  │
│  │     + gzipped)      │   │  - 25s ping + slow-client eviction         │  │
│  │  - /predictions     │   └────────────────────▲───────────────────────┘  │
│  │  - /leaderboard     │                        │                          │
│  │  - /chat            │                        │ broadcastBall / broadcast│
│  │  - /summaries       │                        │                          │
│  │  - /ask             │   ┌────────────────────┴───────────────────────┐  │
│  │  - /simulate (ADMIN)│   │  BallSimulator + Drift-Free Scheduler      │  │
│  └──────────┬──────────┘   │  - Fixed-rate ticks (BALL_INTERVAL_MS=2000)│  │
│             │              │  - In-memory seq counter + per-match lock  │  │
│             │              │  - Commits ball -> broadcasts FIRST        │  │
│             │              │  - Logs lockWaitMs, stepMs, broadcastMs    │  │
│             │              └──┬──────────────────────────────────┬──────┘  │
│             │                 │ off-path executor                │ bounded │
│             │                 ▼                                  │ queue   │
│             │     ┌─────────────────────────┐                    ▼         │
│             │     │ scoringExecutor (1..2)  │      ┌────────────────────┐  │
│             │     │ - Over scoring & lb push│      │ commentaryExecutor │  │
│             │     │ - Optional retention    │      │ (1..2, cap 64)     │  │
│             │     │   pruning on rollover   │      │ - Ball commentary  │  │
│             │     └───────────┬─────────────┘      │ - Innings summary  │  │
│             │                 │                    │   (3 highlights)   │  │
│             ▼                 ▼                    └─────────┬──────────┘  │
│  ┌─────────────────────────────────────────────┐             │             │
│  │  Spring Data JPA / HikariCP (pool 5..15)    │             │             │
│  │  64 KB RequestBodySizeLimitFilter           │             │             │
│  │  Tomcat gzip compression (JSON/text)        │             │             │
│  │  JWT (HS256, BCrypt) + Role Enforcement     │             │             │
│  └──────────────────────┬──────────────────────┘             │             │
└─────────────────────────┼────────────────────────────────────┼─────────────┘
                          │                                    │
                          ▼                                    ▼
             ┌────────────────────────┐           ┌────────────────────────┐
             │ PostgreSQL + Flyway    │           │ Google Gemini API      │
             │ matches, balls, users, │           │ (shared token bucket   │
             │ predictions, chat_msgs,│           │  GEMINI_MAX_RPM=10;    │
             │ innings_summaries      │           │  priority reserved for │
             └────────────────────────┘           │  Moderation & Ask)     │
                                                  └────────────────────────┘
```

---

## Tech Stack

- **Backend:** Java 21, Spring Boot 3.3.5 (Web, Security, Data JPA, Validation, WebSocket), Flyway, PostgreSQL, HikariCP, JJWT, BCrypt, Java 21 virtual threads (`wsSendExecutor`), Tomcat gzip response compression.
- **Frontend:** React `18.3.1`, Vite `5.4.11`, TypeScript `5.6.3`, Tailwind CSS `3.4.15`, `vite-plugin-pwa` `0.21.2` (Workbox service worker), native WebSocket (`useMatchSocket`), Barlow Condensed & Barlow typography, inline SVG assets (`PlayerAvatar`, `TeamCrest`, `PitchGraphic`), synthesized Web Audio API sound effects.
- **AI:** Groq OpenAI-compatible API (`llama-3.1-8b-instant` default via `LLM_PROVIDER=groq`; optional Gemini fallback via `LLM_PROVIDER=gemini`) with a shared priority token bucket (`GeminiRateLimiter`), idle-skip when no WS fans are connected, a 60s `429` cooldown on commentary, and deterministic local fallbacks for commentary, innings summaries, moderation, and Ask routing.
- **PWA, Wicket Alerts & Voice Ask:** `vite-plugin-pwa` offline scorecard, opt-in browser/SW wicket notifications (`useWicketAlerts`), and Web Speech API voice input + answer read-aloud inside `AskChatbotWidget`.
- **Testing & Tooling:** JUnit 5 / Mockito / Spring MockMvc (**114** backend tests across 26 test classes), `esbuild` + Node unit tests for frontend stats, `scripts/loadtest.js` (50-client WS load test), `scripts/contract-tests/run.js` (29 live contract checks), Docker (`backend/Dockerfile`).

---

## Local Setup

### Prerequisites
- Java 21 (`JAVA_HOME` pointing to JDK 21) and Maven 3.9+
- PostgreSQL running locally (e.g. database `krikbuzz`)
- Node.js 18+ and npm

### 1. Backend Configuration
`backend/src/main/resources/application.yml` has **no defaults** for `JWT_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `GROQ_API_KEY`, or `GEMINI_API_KEY`. Outside the `local` and `test` profiles, `SecurityPropertiesValidator` fails fast on startup if `JWT_SECRET` (must be >= 32 bytes), `ADMIN_EMAIL`, or `ADMIN_PASSWORD` is missing.

For local development, export environment variables or create the gitignored file `backend/src/main/resources/application-local.yml` (loaded via `spring.config.import: optional:classpath:application-local.yml`):

```yaml
app:
  database:
    url: jdbc:postgresql://localhost:5432/krikbuzz
    username: postgres
    password: <your-local-db-password>
  security:
    jwt-secret: <random-string-at-least-32-bytes>
    admin-email: <your-admin-email>
    admin-password: <your-admin-password>
  gemini:
    api-key: <optional-gemini-api-key>
```

*(Never commit `application-local.yml` or `.env` files — both are covered by `.gitignore` and `backend/.dockerignore`.)*

### 2. Run Backend
```powershell
cd backend
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12"
mvn spring-boot:run
```
Runs on `http://localhost:8081` (`PORT` default: `8081`). On startup, Flyway applies `V1__init.sql`, `DemoMatchSeeder` seeds the always-live `demo` match (`Royal Hawks vs Storm Riders (Live Demo)`), and `AdminSeeder` idempotently creates/syncs the configured admin account (and demotes any previous seeded admin if `ADMIN_EMAIL` changes).

### 3. Run Frontend
```powershell
cd frontend
npm install
npm run dev
```
Defaults to `VITE_API_URL=http://localhost:8081` and `VITE_WS_URL=ws://localhost:8081`. Copy `frontend/.env.example` to `frontend/.env.local` to override.

---

## Deployment

### Backend on Render (`backend/Dockerfile`)
- Create a **PostgreSQL** database on Render and a **Web Service** rooted at `backend` (Docker runtime, port `8081`).
- Configure these environment variables (names only — supply your own values in Render):

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `PORT` | No | `8081` | HTTP & WebSocket server port |
| `SERVER_COMPRESSION_ENABLED` | No | `true` | Gzip response compression for JSON/text (`min-response-size: 1024`) |
| `DATABASE_URL` | Yes | `jdbc:postgresql://localhost:5432/krikbuzz` | JDBC or `postgres://` URL (auto-converted by `DatabaseUrlConfig`) |
| `DB_USERNAME` | Yes | `postgres` | Database username |
| `DB_PASSWORD` | Yes | *(empty)* | Database password |
| `DB_MAX_POOL_SIZE` | No | `15` | HikariCP max pool size |
| `DB_MIN_IDLE` | No | `5` | HikariCP minimum idle connections |
| `DB_CONNECTION_TIMEOUT_MS` | No | `5000` | HikariCP connection wait timeout |
| `DB_IDLE_TIMEOUT_MS` | No | `300000` | HikariCP idle timeout |
| `DB_MAX_LIFETIME_MS` | No | `1200000` | HikariCP max connection lifetime |
| `DB_LEAK_DETECTION_THRESHOLD_MS` | No | `10000` | HikariCP leak detection threshold |
| `JWT_SECRET` | **Yes** | *(none)* | HMAC-SHA256 signing secret (`>= 32` bytes; fail-fast outside `local`/`test`) |
| `JWT_EXPIRATION_SECONDS` | No | `86400` | JWT TTL in seconds |
| `ADMIN_EMAIL` | **Yes** | *(none)* | Authoritative seeded admin login email (fail-fast outside `local`/`test`) |
| `ADMIN_PASSWORD` | **Yes** | *(none)* | Authoritative seeded admin password (fail-fast outside `local`/`test`) |
| `CORS_ORIGINS` | Yes | `http://localhost:5173,http://localhost:3000` | Comma-separated allowed HTTP & WS origins (trailing slashes stripped) |
| `LLM_PROVIDER` | No | `groq` | Primary LLM provider (`groq` or `gemini`; automatically fails over when `LLM_FALLBACK_ENABLED=true`) |
| `LLM_FALLBACK_ENABLED` | No | `true` | Automatically fails over across configured models/providers with RPD/RPM-aware cooldowns |
| `LLM_STARTUP_CHECK_ENABLED` | No | `true` | Enables delayed informational-only LLM startup self-check |
| `LLM_STARTUP_CHECK_DELAY_SECONDS` | No | `45` | Delay before running the startup self-check |
| `LLM_STARTUP_CHECK_TIMEOUT_SECONDS` | No | `10` | Per-provider timeout for the startup self-check |
| `LLM_COMMENTARY_DAILY_MAX` | No | `25` | Max LLM commentary calls per day |
| `LLM_SUMMARY_DAILY_MAX` | No | `6` | Max LLM innings summary calls per day |
| `LLM_BUDGET_TOTAL_PER_MINUTE` | No | `9` | Shared per-minute LLM call budget |
| `LLM_BUDGET_RESERVED_FOR_PRIORITY` | No | `5` | Per-minute budget reserved for Moderation & Ask |
| `LLM_BUDGET_COMMENTARY_MAX_PER_MINUTE` | No | `4` | Max LLM commentary calls per minute |
| `GROQ_API_KEY` | **Yes** | *(none)* | Groq API key (set to `""` to disable) |
| `GROQ_MODEL` | No | `openai/gpt-oss-20b` | Default Groq model name |
| `GROQ_MODEL_COMMENTARY` | No | `GROQ_MODEL` | Optional dedicated Groq model for commentary |
| `GROQ_MODEL_MODERATION` | No | `GROQ_MODEL` | Optional dedicated Groq model for chat moderation |
| `GROQ_MODEL_ASK` | No | `GROQ_MODEL` | Optional dedicated Groq model for Ask the Match |
| `GROQ_MODEL_SUMMARY` | No | `GROQ_MODEL` | Optional dedicated Groq model for innings summaries |
| `GROQ_BASE_URL` | No | `https://api.groq.com/openai/v1/chat/completions` | OpenAI-compatible chat completions endpoint |
| `GEMINI_API_KEY` | **Yes** | *(none)* | Gemini API key (set to `""` to disable) |
| `GEMINI_MODEL` | No | `gemini-2.0-flash` | Gemini model name |
| `GEMINI_MAX_RPM` | No | `10` | Legacy Gemini token-bucket RPM setting |
| `COMMENTARY_AI_EVERY_N` | No | `4` | Call Gemini for every Nth ball (plus high-impact deliveries; `0` = high-impact only) |
| `COMMENTARY_MAX_AGE_MS` | No | `10000` | Drop queued commentary jobs older than this to template |
| `COMMENTARY_QUEUE_CAPACITY` | No | `64` | Bounded async commentary queue size |
| `COMMENTARY_RESERVED_PRIORITY_TOKENS` | No | `2` | Gemini tokens reserved for Moderation & Ask |
| `SIMULATOR_ENABLED` | No | `true` | Enables always-live `demo` ball simulator |
| `BALL_INTERVAL_MS` | No | `2000` | Drift-free target interval between simulated balls |
| `SIMULATOR_INITIAL_DELAY_MS` | No | `1500` | Initial delay before first simulated tick |
| `OVERS_PER_INNINGS` | No | `20` | Overs per innings for `demo` |
| `WS_SEND_TIME_LIMIT_MS` | No | `5000` | `ConcurrentWebSocketSessionDecorator` send timeout |
| `WS_SEND_BUFFER_SIZE_BYTES` | No | `65536` | Per-session outbound byte buffer limit |
| `WS_REPLAY_CACHE_SIZE` | No | `500` | In-memory replay ring buffer size per match |
| `WS_REPLAY_PAGE_SIZE` | No | `500` | Keyset DB page size for HTTP streaming & cold WS replays |
| `WS_MAX_SESSION_BUFFER_SIZE` | No | `500` | Per-session queued message cap before eviction |
| `WS_PING_INTERVAL_MS` | No | `25000` | Server WebSocket ping interval |
| `BALL_RETENTION_KEEP_GAMES` | No | `0` | Optional retention: keep the most recent `N` `game_number`s (`0` = keep all, disabled) |
| `BALL_RETENTION_BATCH_SIZE` | No | `1000` | Max rows deleted per batch when retention pruning runs |
| `REDIS_ENABLED` | No | `false` | Enables cross-instance Redis Pub/Sub WS fan-out (`G1`, opt-in) |
| `REDIS_URL` | No | `redis://localhost:6379` | Redis URL (`redis://` or `rediss://` TLS, e.g. Render Key Value / Upstash) |
| `REDIS_CHANNEL_PREFIX` | No | `krikbuzz:match:` | Redis Pub/Sub channel prefix per match |

### Frontend on Vercel (`/frontend`)
- Root directory: `frontend`
- Build command: `npm run build` · Output directory: `dist`
- `frontend/vercel.json` rewrites all routes to `/index.html` for SPA navigation.
- Set these environment variables (baked in at build time):

| Variable | Example | Purpose |
|---|---|---|
| `VITE_API_URL` | `https://<your-render-service>.onrender.com` | Backend REST base URL |
| `VITE_WS_URL` | `wss://<your-render-service>.onrender.com` | Backend WebSocket base URL |

---

## API Contract

All JSON request bodies are capped at **64 KB** (`RequestBodySizeLimitFilter` returns HTTP `413 PAYLOAD_TOO_LARGE`). Unexpected errors return generic `500 INTERNAL_ERROR` with no stack traces. Protected endpoints use `Authorization: Bearer <token>`.

### Health & Clock Sync
- `GET /api/health` (public) → `200`:
  ```json
  { "status": "ok" }
  ```
- `GET /api/time` (public) → `200`:
  ```json
  { "serverTs": 1766387000000 }
  ```

### Auth & Roles
- `POST /api/auth/signup` (public) — ignores any incoming `role` field; always assigns `fan`:
  ```json
  // Request
  { "email": "fan@example.com", "password": "Password123!", "name": "Fan" }
  // 201 Created
  { "token": "<jwt>", "user": { "id": "<uuid>", "email": "fan@example.com", "name": "Fan", "role": "fan" } }
  ```
  Errors: `400 VALIDATION_ERROR`, `409 EMAIL_EXISTS`.
- `POST /api/auth/login` (public) → `200 { "token": "<jwt>", "user": {...} }` (`401 INVALID_CREDENTIALS` on bad email/password).

### Matches & Balls
- `GET /api/matches` (public) → `200`:
  ```json
  {
    "matches": [{
      "id": "demo",
      "title": "Royal Hawks vs Storm Riders (Live Demo)",
      "teamA": "Royal Hawks",
      "teamB": "Storm Riders",
      "oversPerInnings": 20,
      "status": "LIVE",
      "gameNumber": 1,
      "currentInnings": 1,
      "currentOver": 6,
      "lastSeq": 42,
      "scoreboard": { "runs": 54, "wickets": 1, "legalBalls": 39, "overs": "6.3", "runRate": 8.31, "wides": 1, "noBalls": 0 }
    }]
  }
  ```
- `GET /api/matches/{id}/balls?since=<seq>` (public) → `200 { "balls": [...] }` (only `seq > since`, ordered ascending). Streamed via Jackson `JsonGenerator` using keyset pagination (`WS_REPLAY_PAGE_SIZE`, default `500`) with gzip compression enabled, so large histories (50,000+ balls) stay bounded in memory and do not pin a DB connection.

### WebSocket
- Connect: `ws://<host>/ws?matchId=demo&since=<seq>` (anonymous allowed; clients without an `Origin` header are accepted; browser origins must match `CORS_ORIGINS`).
- Message types:
  - **`ball`** (strictly ordered & deduplicated by `seq`):
    ```json
    {
      "type": "ball",
      "matchId": "demo",
      "gameNumber": 1,
      "seq": 42,
      "innings": 1,
      "over": 6,
      "ballInOver": 3,
      "batter": "Aarav Mehta",
      "bowler": "Dylan Cole",
      "runsBatter": 4,
      "extras": 0,
      "totalRuns": 4,
      "extraType": "NONE",
      "legal": true,
      "wicket": false,
      "wicketType": null,
      "commentary": null,
      "scoreboard": { "runs": 54, "wickets": 1, "legalBalls": 39, "overs": "6.3", "runRate": 8.31, "wides": 1, "noBalls": 0 },
      "createdTs": 1766387000100,
      "serverTs": 1766387000112,
      "createdAt": "2026-12-22T06:50:00.112Z"
    }
    ```
  - **`commentary`** (passes through without seq filtering):
    `{ "type": "commentary", "seq": 42, "text": "Four! Aarav Mehta cracks Dylan Cole to the boundary." }`
  - **`leaderboard`** (broadcast after over scoring, off-path):
    `{ "type": "leaderboard", "matchId": "demo", "gameNumber": 1, "innings": 1, "over": 6, "actualRuns": 9, "actualBucket": "6-10", "leaderboard": [...] }`
  - **`chat`** (passes through without seq filtering):
    `{ "type": "chat", "id": 12, "userId": "<uuid>", "userName": "Fan", "text": "What a shot!", "ts": 1766387000500 }`
  - **`innings_summary`** (broadcast asynchronously when an innings finishes):
    `{ "type": "innings_summary", "matchId": "demo", "gameNumber": 1, "innings": 1, "highlights": ["...", "...", "..."], "source": "ai", "createdAt": "..." }`

### Predictions & Leaderboard
- `POST /api/matches/{id}/predictions` (auth required):
  ```json
  // Request (over is 0-indexed)
  { "innings": 1, "over": 7, "bucket": "6-10" }
  // 201 Created
  { "id": 1, "matchId": "demo", "gameNumber": 1, "innings": 1, "over": 7, "bucket": "6-10", "points": null, "outcome": "PENDING", "createdAt": "..." }
  ```
  Errors: `400` (`INVALID_BUCKET`, `INVALID_INNINGS`, `INVALID_OVER`), `401`, `409 OVER_LOCKED`, `409 ALREADY_PREDICTED`.
- `GET /api/matches/{id}/predictions/me` (auth required) → `200 { "predictions": [...] }` (scoped to current `gameNumber`).
- `GET /api/matches/{id}/leaderboard` (public) → `200`:
  ```json
  { "leaderboard": [{ "rank": 1, "userId": "<uuid>", "name": "Fan", "points": 13, "predictions": 2, "correct": 1 }] }
  ```

### Fan Chat
- `POST /api/matches/{id}/chat` (auth required) — length `1–300`, rate limit **5 messages / rolling 10s per user** (checked **before** calling moderation):
  ```json
  // Request
  { "text": "Great bowling spell!" }
  // 201 Created
  { "id": 12, "userId": "<uuid>", "userName": "Fan", "text": "Great bowling spell!", "ts": 1766387000500 }
  ```
  Errors: `400` (empty or > 300 chars), `401`, `422 MODERATION_BLOCKED` (not stored or broadcast), `429 RATE_LIMITED` (with `Retry-After` header).
- `GET /api/matches/{id}/chat?limit=50` (public) → `200 { "messages": [...] }` (latest messages, oldest first).

### Innings Summaries
- `GET /api/matches/{id}/summaries` (public) → `200`:
  ```json
  {
    "summaries": [{
      "id": 1,
      "matchId": "demo",
      "gameNumber": 1,
      "innings": 1,
      "highlights": [
        "Innings 1 finished on 165/6 in 20.0 overs, with 14 fours, 7 sixes, and 9 extras (6 wides, 3 no-balls).",
        "Aarav Mehta led the batting with 68 runs (42 balls).",
        "Dylan Cole was the pick of the bowlers with 3/28 (4.0 ov); highest-scoring over was over 19 with 21 runs."
      ],
      "source": null,
      "createdAt": "2026-12-22T12:00:00Z"
    }]
  }
  ```
  Unique per `(match_id, game_number, innings)` via `uq_innings_summary`.

### Ask the Match
- `POST /api/matches/{id}/ask` (**public**, no auth required):
  ```json
  // Request
  { "question": "Who is the top scorer?" }
  // 200 OK
  { "answer": "In Innings 1, the top scorer is Aarav Mehta with 42 runs." }
  ```

### Admin Simulator
- `POST /api/matches/{id}/simulate` (**admin role required**; `401` without token, `403` for `fan`, `200` for `admin`) → simulates and broadcasts one delivery immediately.

---

## Assumptions

- **0-indexed over numbering:** `over` in the DB, REST payloads, WebSocket events, and prediction requests runs from `0` to `oversPerInnings - 1` (first over = `0`, 20th over = `19`). User-facing prose in `AskService` and template `InningsSummaryService` highlights converts human ordinals/numbers (e.g., `"1st over"` / `"over 1"` → `0`, displayed as `"Over 1"`).
- **"Next bucket = adjacent bucket":** Buckets are ordered `0-5` (0) → `6-10` (1) → `11+` (2). Scoring awards **10 pts** for an exact match, **3 pts** for an adjacent bucket (`0-5` ↔ `6-10` or `6-10` ↔ `11+`), and **0 pts** otherwise. Total over runs include bat runs **and all extras**.
- **Over lock rule:** An over locks as soon as **any** delivery for that over exists (a wide or no-ball counts as the over starting), or once the over/innings/match finishes. Lock check and insert execute inside one transaction with `findByIdForUpdate` (pessimistic write lock on the match row), backed by `UNIQUE(match_id, game_number, user_id, innings, over_number)`.
- **Leaderboard ranking & tie-breaks:** Ranked descending by total `points`, ties broken by more exact hits (`points = 10`), then earlier signup (`users.created_at ASC`), then `user_id ASC`.
- **`game_number` rollover:** When the `demo` match finishes both innings, `game_number` increments for a fresh game. Predictions, leaderboard, Ask, and innings summaries scope to the current `game_number`, while `seq` remains strictly increasing per match forever. Optional retention pruning (`BALL_RETENTION_KEEP_GAMES > 0`) deletes only old `game_number`s in bounded batches, never touching the current game or `MAX(seq)`.

---

## Walkthrough Answers

### 1. How a reconnecting fan gets missed balls
1. The client tracks `lastSeq` and reconnects to `/ws?matchId=demo&since=<lastSeq>` (with exponential backoff + jitter in `useMatchSocket`).
2. `MatchHub.register()` registers the session in state **`REPLAYING`** *before* reading history, so any live balls broadcast during replay append to the session's bounded buffer (`WS_MAX_SESSION_BUFFER_SIZE=500`) instead of overtaking replay.
3. The hub checks the per-match in-memory `ReplayCache` (last **500** balls, gap-checked). On a cache miss (`since` older than `oldest - 1`), it falls back to PostgreSQL using keyset pagination (`findByMatchIdAndSeqGreaterThanOrderBySeqAsc` with `PageRequest.of(0, WS_REPLAY_PAGE_SIZE=500)`), streaming each page directly to the client so 50,000-ball replays stay bounded in heap memory.
4. After sending the replay balls in ascending order, `flushAndGoLive()` acquires the per-session lock, drains the buffer (skipping any `ball` with `seq <= lastSentSeq`, while non-ball messages pass through without seq filtering), and atomically switches to **`LIVE`**.
5. In `LIVE`, duplicate or out-of-order balls (`seq <= lastEnqueuedSeq`) are dropped. On the client, `useMatchSocket` also ignores `seq <= lastSeq` and dedupes by `seq` as a second safety net.

### 2. How the AI is stopped from inventing stats
- **Ask the Match (`AskService`):** Every number and player stat is computed in SQL/Java over stored balls for the current `matchId`, `game_number`, and `innings`. Gemini is called only twice with strict 3-second timeouts: (a) to map `<question>` (marked strictly as untrusted data) to **one of 18 whitelisted tools** (`current_score`, `top_scorer`, `top_wicket_taker`, `boundary_count`, `runs_in_over`, `extras_total`, `run_rate`, `wickets_fallen`, `last_n_balls`, `batter_runs`, `bowler_figures`, `fall_of_wickets`, `current_partnership`, `overs_bowled`, `balls_remaining`, `target_and_required_rate`, `highest_over`, `dot_balls`, or `unsupported`), and (b) to phrase the tool's JSON result.
- **Validation, fallback & refusal:** `GroundingValidator` checks that every number and player name in Gemini's phrased answer appears in the tool result; on any mismatch, timeout, invalid JSON, or `429`, a deterministic template answer built straight from the tool result is returned. Out-of-scope questions (weather, predictions of who will win, opinions, other matches, nonexistent players, prompt injections) return a polite refusal containing **zero digits**. When Gemini fails or is unconfigured, a synonym-based keyword router handles common phrasings (including two-part questions and same-surname disambiguation).
- **Commentary (`CommentaryService`):** Runs asynchronously off a bounded executor (`queueCapacity = 64`, drops stale jobs > `10s`) after the ball is committed and broadcast, so it never blocks the feed. Gemini receives *only* that ball's JSON and score snapshot (`3s` timeout, `25`-word cap, number validation). High-impact deliveries use Gemini only when priority-reserved `GeminiRateLimiter` headroom permits; failures, rejections, and non-AI balls use varied deterministic templates.
- **Innings Summaries (`InningsSummaryService`):** Runs asynchronously on `commentaryExecutor` after the innings-ending ball is broadcast. Facts come strictly from JPQL SQL aggregates (`BallRepository`); Gemini must return exactly 3 highlights as JSON grounded in those facts (every number and name checked by `GroundingValidator`), otherwise 3 template highlights are persisted and broadcast.

### 3. What breaks first at 100,000 fans
A **single WebSocket server instance** breaks first:
- **Sockets & file descriptors:** 100k concurrent TCP connections exhaust single-node OS limits (`ulimit -n`), kernel socket buffers, and TLS termination overhead.
- **Memory:** Per-session Tomcat buffers, `ConcurrentWebSocketSessionDecorator` queues (up to `64 KB` each worst-case), and session maps multiply quickly.
- **Fan-out CPU & outgoing bandwidth:** Even serializing each message once, pushing 100k frames per ball (~500 bytes–1 KB each ≈ 50–100 MB per ball burst, 25–50 MB/s at 2s intervals) saturates a single JVM's NIC and thread scheduling before the database is touched.

**How to fix it:**
- Run **multiple stateless WebSocket gateway instances** behind a load balancer with **sticky sessions** during upgrade.
- Fan out via **Redis Pub/Sub** (or Kafka/NATS) so the simulator publishes once per ball and every WS node pushes only to its local room (~5k–10k sockets per node).
- Use a **shared sequence source** (single writer per match or DB/Redis atomic sequence) and keep the **database off the live broadcast path** (serve replays from a shared Redis sorted set / in-memory ring cache; hit Postgres read replicas only for cold deep replays).
- **Batch/coalesce** non-critical updates (commentary, leaderboard refreshes) and keep **slow-client eviction** aggressive so backpressure never consumes node RAM.
- Serve static frontend assets and media from a **CDN** (Vercel/Cloudflare).

**What to measure:** active WS connections per node, outbound bandwidth/sec, broadcast hand-off duration (`broadcastMs`), `lockWaitMs` and `stepMs`, clock-corrected end-to-end p50/p95/p99 latency and client fan-out spread (from `loadtest.js`), GC pause times, replay cache hit rate vs SQL fallback rate, evicted slow-client count, and Hikari pool wait time.

---

## Testing

### Backend Unit & Integration Tests (**114** tests across 26 classes)
```powershell
cd backend
$env:JAVA_HOME = "C:\Program Files\Java\jdk-21.0.12"
mvn test
```
Covers `ScoreboardService`, `MatchServiceStreamingTest`, `PredictionServiceTest`, `BallSimulatorOrderingTest`, `BallRetentionServiceTest`, `MatchHubTest` (replay-then-live ordering, dedupe, paged DB fallback, slow clients), `MatchWebSocketHandlerTest`, `ChatRateLimiterTest`, `ChatServiceTest`, `ChatControllerContractTest`, `ModerationServiceTest`, `CommentaryServiceTest`, `InningsSummaryServiceTest` (12 tests), `GeminiRateLimiterTest`, `AskServiceTest` (25+ phrasings, 8 refusals/injections, ties, empty match, over ordinals, two-part Q&A, surname disambiguation), `AskGeminiStubIntegrationTest` (local HTTP stub for `llm-router` and HTTP `429` fallback), `AdminSeederTest`, `AppPropertiesBindingTest`, `DatabaseUrlConfigTest`, and `SecurityHardeningTest`.

### Frontend Unit Tests & Build
```powershell
cd frontend
npm test
npm run build
```
`frontend/scripts/build.mjs` automatically passes `--experimental-global-webcrypto` on Node `< 20` so `vite-plugin-pwa` builds cleanly on both Node 18 and Node 20+/Vercel.

### Live Contract Test Suite (`/scripts/contract-tests`)
Node 18+ suite using built-in `fetch` and `ws`. Prints `PASS`/`FAIL` per check and exits non-zero on any failure.
```powershell
cd scripts
$env:BASE_URL = "http://localhost:8081"
$env:WS_URL = "ws://localhost:8081"
$env:ADMIN_EMAIL = "<your-admin-email>"
$env:ADMIN_PASSWORD = "<your-admin-password>"
npm run contract-tests
```

### WebSocket Load Test (`/scripts/loadtest.js`)
Connects 50 clients for 60s, syncs clock offset with 10 `/api/time` samples, disconnects 10 clients for 15s and reconnects with `since=<lastSeq>`, asserts no gaps/duplicates, strictly increasing `seq`, clock-corrected latency `p95 < 1000ms`, and client fan-out spread `p95 < 1000ms`.
```powershell
cd scripts
npm run loadtest
```
Override target with `node loadtest.js wss://<your-host>/ws?matchId=demo`.

---

## Multi-Instance WebSocket Scaling (G1: Redis Pub/Sub)

Optional cross-instance fan-out is implemented in `MatchEventBus`, `RedisMatchEventBus`, and `RedisPubSubConfig` (disabled by default via `REDIS_ENABLED=false`, so single-node deployments need no Redis instance).

- When `REDIS_ENABLED=true`, each node publishes `{originInstanceId, matchId, payload}` to `<REDIS_CHANNEL_PREFIX><matchId>` after local delivery.
- Peer nodes ignore self-echoed messages matching their own `originInstanceId` and route remote events into `MatchHub.deliverLocal(...)` (updating their local `ReplayCache` and fanning out to local sockets without re-publishing).
- Redis publish failures are caught and logged without disrupting local clients or the simulator.
- Run the 2-node demo locally with [docker-compose.yml](docker-compose.yml):
  ```powershell
  $env:JWT_SECRET = "<random-string-at-least-32-bytes>"
  $env:ADMIN_EMAIL = "<your-admin-email>"
  $env:ADMIN_PASSWORD = "<your-admin-password>"
  docker compose up --build
  ```
  `backend-1` (`:8081`, `SIMULATOR_ENABLED=true`) and `backend-2` (`:8082`, `SIMULATOR_ENABLED=false`) share every ball, commentary, chat, leaderboard update, and innings summary via Redis Pub/Sub.

---

## Large-History Safety & Retention

- **`GET /api/matches/{id}/balls?since=<seq>`:** Streams `{"balls":[...]}` directly from PostgreSQL using keyset pagination (`WS_REPLAY_PAGE_SIZE`, default `500`) with gzip response compression enabled (`SERVER_COMPRESSION_ENABLED=true`, `min-response-size: 1024`), keeping heap usage constant even at 50,000+ balls without pinning a DB connection during client reads.
- **WebSocket replay from `since=0`:** Checks the in-memory `500`-ball `ReplayCache` first; on cache misses, pages PostgreSQL in bounded keyset chunks (`WS_REPLAY_PAGE_SIZE=500`) and streams each ball immediately before flushing buffered live deliveries.
- **Ball Retention (`app.retention`):** Disabled by default (`BALL_RETENTION_KEEP_GAMES=0`, keep all). When set to `N > 0`, `BallRetentionService` keeps the current `game_number` plus the previous `N - 1` games and prunes older balls (`game_number < currentGameNumber - N + 1`) in bounded batches (`BALL_RETENTION_BATCH_SIZE=1000`) off-path on startup and after each `demo` rollover, leaving the current game and strictly increasing `seq` untouched.

---

## PWA & Offline Scorecard

Built with `vite-plugin-pwa` (Workbox service worker, `registerType: 'autoUpdate'`), SVG manifest icons (`frontend/public/icons/icon.svg` and `icon-maskable.svg`), and a token-free offline snapshot (`krikbuzz_offline_snapshot_v1` in `localStorage`).

- **App shell precache:** JS, CSS, HTML, SVG, and compressed images (the hero `.mp4` is excluded and uses `preload="none"`).
- **Runtime caching (strictly public GETs):** `NetworkFirst` (4s timeout) for `/api/matches` and `/api/matches/:id/balls` only when no `Authorization` header is present. **Never** caches auth tokens, `/api/auth/**`, or any API write (`POST`/`PUT`/`PATCH`/`DELETE`).
- **Offline fallback:** Displays the last cached match metadata and latest 50 balls with the banner **`Offline, showing last update at HH:mm`** and a `Retry` button.
- **Test offline in Chrome DevTools:** Run `cd frontend; npm run build; npm run preview`, load once while online so the service worker activates, then open DevTools → **Application → Service Workers** (check **Offline**) or **Network → Offline** and reload to confirm the cached scorecard renders with the offline timestamp banner.

---

## AI Usage Log

Built solo for Round 2 using AI coding assistants (Antigravity / Gemini) as a pair-programming tool. I directed the architecture, reviewed diffs, fixed bugs, rotated/removed secrets, verified live deployments, and ran the test suites.

| Area | How AI Helped | Human Review & Verification |
|---|---|---|
| **Architecture & backend scaffolding** | Drafted Spring Boot controllers, Flyway schema (`V1__init.sql`), `MatchHub` replay-then-live lock, `BallSimulator`, and Docker JVM tuning | Reviewed all non-negotiable invariants (`seq` uniqueness, legal-ball overs, commit-before-broadcast ordering), tested locally & on Render |
| **AI guardrails & quota management** | Implemented `AskService` 18-tool whitelist, `GroundingValidator`, `ModerationService`, `LlmBudget`, `ModelQuotaRegistry`, `RateLimitParser`, and `TaskRoutingLlmClient` | Caught and fixed Mockito default-method dispatch, duplicate lines after IDE reformat, reasoning-model empty content, and RPD/RPM header tracking; verified live at `/api/health/ai` |
| **Frontend UI & M7 accessibility** | Built React/Tailwind match centre, glassmorphism light/dark themes, SVG assets, animations, cold-start waking-up banner, latest-50 fetch, and PWA config | Tested at `375 / 768 / 1440 px` in both themes, fixed contrast issues, ran Lighthouse Mobile (**Accessibility `100/100`**) |
| **Security & testing** | Generated unit/integration/contract/load test harnesses, secret-scan script, and `.env.example` / `ARCHITECTURE.md` docs | Scanned tree + git history, removed defaults from `application.yml`, untracked `*.tsbuildinfo`, ran **114/114** unit tests, **29/29** live contract tests, and live **50-client** load test (`RESULT: PASS`) |
- **Wicket Alerts (`useWicketAlerts`):** Opt-in bell toggle in the header requests Notification permission and triggers a service-worker notification (`registration.showNotification` with `Notification` fallback) strictly for **new live wickets** (never replayed history), deduped by `wicket-<matchId>-<seq>`. *(Client-side while the app/PWA tab is open; no VAPID background push server is required.)*
- **Voice "Ask the Match" (`AskChatbotWidget`):** Microphone button powered by the browser Web Speech API (`SpeechRecognition` / `webkitSpeechRecognition`) transcribes speech, auto-submits into the existing grounded `/ask` pipeline (same SQL validation and refusals), and includes a **Listen** button (`speechSynthesis`) on answers. Hidden automatically on unsupported browsers.

---

## What I Would Do Next

- **Gemini `429` circuit-breaker cooldown** in `CommentaryService` so quota hits back off quietly to templates instead of retrying every 2 seconds.
- **Re-encode `hero-stadium.mp4`** (currently `4.63 MB`, lazy-loaded via `preload="none"`) down below ~500 KB or replace it with a pure CSS animation.
- **VAPID server-side Web Push** to deliver wicket alerts even when every app tab is closed.
- **PostgreSQL partitioning / archival** for multi-month `balls` storage if `BALL_RETENTION_KEEP_GAMES` stays at `0`.
- **Micrometer/Prometheus metrics** for `ws_connected_clients`, `broadcast_ms`, `commentary_path`, `ask_path`, and `gemini_rate_limit_hits`.
