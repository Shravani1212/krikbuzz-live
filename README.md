# Krikbuzz Live

A real-time cricket match centre built for mobile and desktop fans: ball-by-ball live scores over WebSocket with gap-free reconnect replay, next-over predictions with a live leaderboard, rate-limited & AI-moderated fan chat, async AI commentary, and a grounded **Ask the Match** Q&A assistant.

---

## Architecture

```text
                        ┌────────────────────────────────────┐
                        │   React + Vite + TS + Tailwind     │
                        │   (Vercel · Night Match Broadcast) │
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
│  │  - /api/time        │   │  - Per-session REPLAYING -> LIVE lock      │  │
│  │  - /api/auth/*      │   │  - Virtual-thread async per-session sends  │  │
│  │  - /api/matches/*   │   │  - ConcurrentWebSocketSessionDecorator     │  │
│  │  - /predictions     │   │  - 25s ping + slow-client eviction         │  │
│  │  - /leaderboard     │   └────────────────────▲───────────────────────┘  │
│  │  - /chat            │                        │                          │
│  │  - /ask             │                        │ broadcastBall / broadcast│
│  │  - /simulate (ADMIN)│                        │                          │
│  └──────────┬──────────┘   ┌────────────────────┴───────────────────────┐  │
│             │              │  BallSimulator + Drift-Free Scheduler      │  │
│             │              │  - Fixed-rate ticks (BALL_INTERVAL_MS=2000)│  │
│             │              │  - In-memory seq counter + per-match lock  │  │
│             │              │  - Commits ball -> broadcasts FIRST        │  │
│             │              └──┬──────────────────────────────────┬──────┘  │
│             │                 │ off-path executor                │ bounded │
│             │                 ▼                                  │ queue   │
│             │     ┌─────────────────────────┐                    ▼         │
│             │     │ scoringExecutor (1..2)  │      ┌────────────────────┐  │
│             │     │ Idempotent over scoring │      │ commentaryExecutor │  │
│             │     │ -> broadcast leaderboard│      │ (1..2, cap 64)     │  │
│             │     └───────────┬─────────────┘      │ Gemini or template │  │
│             │                 │                    │ -> persist & push  │  │
│             ▼                 ▼                    └─────────┬──────────┘  │
│  ┌─────────────────────────────────────────────┐             │             │
│  │  Spring Data JPA / HikariCP (pool 5..15)    │             │             │
│  │  64 KB RequestBodySizeLimitFilter           │             │             │
│  │  JWT (HS256, BCrypt) + Role Enforcement     │             │             │
│  └──────────────────────┬──────────────────────┘             │             │
└─────────────────────────┼────────────────────────────────────┼─────────────┘
                          │                                    │
                          ▼                                    ▼
             ┌────────────────────────┐           ┌────────────────────────┐
             │ PostgreSQL + Flyway    │           │ Google Gemini API      │
             │ matches, balls, users, │           │ (shared token bucket   │
             │ predictions, chat_msgs │           │  GEMINI_MAX_RPM=10;    │
             └────────────────────────┘           │  priority reserved for │
                                                  │  Moderation & Ask)     │
                                                  └────────────────────────┘
```

---

## Tech Stack

- **Backend:** Java 21, Spring Boot 3.3.5 (Web, Security, Data JPA, Validation, WebSocket), Flyway, PostgreSQL, HikariCP, JJWT `0.12.6`, BCrypt, Java 21 virtual threads (`wsSendExecutor`).
- **Frontend:** React `18.3.1`, Vite `5.4.11`, TypeScript `5.6.3`, Tailwind CSS `3.4.15`, native WebSocket (`useMatchSocket`), Barlow Condensed & Barlow typography, synthesized Web Audio API sound effects.
- **AI:** Google Gemini REST API (`gemini-2.0-flash` default) with a shared priority token bucket (`GeminiRateLimiter`) and deterministic local fallbacks for commentary, moderation, and Ask routing.
- **Testing & Tooling:** JUnit 5 / Mockito / Spring MockMvc (59 backend unit/contract tests), `esbuild` + Node unit tests for frontend stats, `scripts/loadtest.js` (50-client WS load test), `scripts/contract-tests/run.js` (live contract suite), Docker (`backend/Dockerfile`).

---

## Local Setup

### Prerequisites
- Java 21 (`JAVA_HOME` pointing to JDK 21) and Maven 3.9+
- PostgreSQL running locally (database e.g. `krikbuzz`)
- Node.js 18+ and npm

### 1. Backend Configuration
`backend/src/main/resources/application.yml` intentionally has **no secret defaults** for `JWT_SECRET`, `ADMIN_PASSWORD`, or `GEMINI_API_KEY`. Outside the `local` and `test` profiles, `SecurityPropertiesValidator` fails fast on startup if `JWT_SECRET` (must be >= 32 bytes) or `ADMIN_PASSWORD` is missing.

For local development, either export environment variables or create the gitignored file `backend/src/main/resources/application-local.yml` (loaded automatically via `spring.config.import: optional:classpath:application-local.yml`):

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
Runs on `http://localhost:8081` (`PORT` default: `8081`). Flyway applies migrations automatically, seeds the always-live `demo` match, and seeds/syncs the configured admin account.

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
- Create a **PostgreSQL** database on Render and a **Web Service** pointing at the `backend` root directory (Docker runtime, port `8081`).
- Set these environment variables (names only — supply your own values in Render):

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `PORT` | No | `8081` | HTTP & WebSocket server port |
| `DATABASE_URL` | Yes | `jdbc:postgresql://localhost:5432/krikbuzz` | JDBC or `postgres://` URL (auto-converted by `DatabaseUrlConfig`) |
| `DB_USERNAME` | Yes | `postgres` | Database username |
| `DB_PASSWORD` | Yes | *(empty)* | Database password |
| `DB_MAX_POOL_SIZE` | No | `15` | HikariCP max pool size |
| `DB_MIN_IDLE` | No | `5` | HikariCP minimum idle connections |
| `DB_CONNECTION_TIMEOUT_MS` | No | `5000` | HikariCP connection wait timeout |
| `DB_IDLE_TIMEOUT_MS` | No | `300000` | HikariCP idle timeout |
| `DB_MAX_LIFETIME_MS` | No | `1200000` | HikariCP max connection lifetime |
| `DB_LEAK_DETECTION_THRESHOLD_MS` | No | `10000` | HikariCP leak detection threshold |
| `JWT_SECRET` | **Yes** | *(empty)* | HMAC-SHA256 signing secret (`>= 32` bytes; fail-fast outside `local`/`test`) |
| `JWT_EXPIRATION_SECONDS` | No | `86400` | JWT TTL in seconds |
| `ADMIN_EMAIL` | Yes | *(empty)* | Seeded admin login email |
| `ADMIN_PASSWORD` | **Yes** | *(empty)* | Seeded admin password (fail-fast outside `local`/`test`) |
| `CORS_ORIGINS` | Yes | `http://localhost:5173,http://localhost:3000` | Comma-separated allowed HTTP & WS origins (include your Vercel URL) |
| `GEMINI_API_KEY` | No | *(empty)* | Optional Gemini API key (app falls back cleanly if unset) |
| `GEMINI_MODEL` | No | `gemini-2.0-flash` | Gemini model name |
| `GEMINI_MAX_RPM` | No | `10` | Shared Gemini rate-limit budget (requests/min) |
| `COMMENTARY_AI_EVERY_N` | No | `4` | Call Gemini for every Nth ball (plus high-impact deliveries) |
| `COMMENTARY_MAX_AGE_MS` | No | `10000` | Drop queued commentary jobs older than this to template |
| `COMMENTARY_QUEUE_CAPACITY` | No | `64` | Bounded async commentary queue size |
| `COMMENTARY_RESERVED_PRIORITY_TOKENS` | No | `2` | Gemini tokens reserved for Moderation & Ask |
| `SIMULATOR_ENABLED` | No | `true` | Enables always-live `demo` ball simulator |
| `BALL_INTERVAL_MS` | No | `2000` | Drift-free target interval between simulated balls |
| `SIMULATOR_INITIAL_DELAY_MS` | No | `1500` | Initial delay before first simulated tick |
| `OVERS_PER_INNINGS` | No | `20` | Overs per innings for `demo` |
| `SERVER_COMPRESSION_ENABLED` | No | `true` | Enables gzip response compression for JSON/text (`min-response-size: 1024`) |
| `WS_SEND_TIME_LIMIT_MS` | No | `5000` | `ConcurrentWebSocketSessionDecorator` send timeout |
| `WS_SEND_BUFFER_SIZE_BYTES` | No | `65536` | Per-session outbound byte buffer limit |
| `WS_REPLAY_CACHE_SIZE` | No | `500` | In-memory replay ring buffer size per match |
| `WS_REPLAY_PAGE_SIZE` | No | `500` | Keyset DB page size for HTTP streaming & cold WS replays |
| `WS_MAX_SESSION_BUFFER_SIZE` | No | `500` | Per-session queued message cap before eviction |
| `WS_PING_INTERVAL_MS` | No | `25000` | Server WebSocket ping interval |
| `BALL_RETENTION_KEEP_GAMES` | No | `0` | Optional retention window: keep the most recent `N` `game_number`s (`0` = keep all, disabled) |
| `BALL_RETENTION_BATCH_SIZE` | No | `1000` | Max rows deleted per batch when retention pruning runs |

### Frontend on Vercel (`/frontend`)
- Root directory: `frontend`
- Build command: `npm run build` · Output directory: `dist`
- `frontend/vercel.json` rewrites all routes to `/index.html` for SPA navigation.
- Set these environment variables:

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
- `POST /api/auth/signup` (public) — ignores any incoming `role` field (`@JsonIgnoreProperties(ignoreUnknown = true)`); always assigns `fan`:
  ```json
  // Request
  { "email": "fan@example.com", "password": "Password123!", "name": "Fan" }
  // 201 Created
  { "token": "<jwt>", "user": { "id": "<uuid>", "email": "fan@example.com", "name": "Fan", "role": "fan" } }
  ```
  Errors: `400 VALIDATION_ERROR`, `409 EMAIL_EXISTS`.
- `POST /api/auth/login` (public) → `200 { "token": "<jwt>", "user": {...} }` (`401 INVALID_CREDENTIALS` on bad email/password).

### Matches & Balls
- `GET /api/matches` (public) → `200 { "matches": [{ "id": "demo", "title": "...", "teamA": "India XI", "teamB": "Australia XI", "oversPerInnings": 20, "gameNumber": 1, "currentInnings": 1, "status": "LIVE" }] }`.
- `GET /api/matches/{id}/balls?since=<seq>` (public) → `200 { "balls": [...] }` (only `seq > since`, ordered ascending).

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
      "batter": "Virat Kohli",
      "bowler": "Pat Cummins",
      "runsBatter": 4,
      "extras": 0,
      "totalRuns": 4,
      "extraType": "NONE",
      "legal": true,
      "wicket": false,
      "wicketType": null,
      "commentary": null,
      "scoreboard": { "runs": 54, "wickets": 1, "legalBalls": 39, "overs": "6.3", "runRate": 8.31 },
      "createdTs": 1766387000100,
      "serverTs": 1766387000112,
      "createdAt": "2026-12-22T06:50:00.112Z"
    }
    ```
  - **`commentary`** (passes through without seq filtering):
    `{ "type": "commentary", "seq": 42, "text": "Four! Virat Kohli cracks Pat Cummins to the boundary." }`
  - **`leaderboard`** (broadcast after over scoring, off-path):
    `{ "type": "leaderboard", "matchId": "demo", "gameNumber": 1, "innings": 1, "over": 6, "actualRuns": 9, "actualBucket": "6-10", "leaderboard": [...] }`
  - **`chat`** (passes through without seq filtering):
    `{ "type": "chat", "id": 12, "userId": "<uuid>", "userName": "Fan", "text": "What a shot!", "ts": 1766387000500 }`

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

### Ask the Match
- `POST /api/matches/{id}/ask` (**public**, no auth required):
  ```json
  // Request
  { "question": "Who is the top scorer?" }
  // 200 OK
  { "answer": "In Innings 1, the top scorer is Virat Kohli with 42 runs." }
  ```

### Admin Simulator
- `POST /api/matches/{id}/simulate` (**admin role required**; `401` without token, `403` for `fan`, `200` for `admin`) → simulates and broadcasts one delivery immediately.

---

## Assumptions

- **0-indexed over numbering:** `over` runs from `0` to `oversPerInnings - 1`, matching the `over` field in every ball REST/WebSocket payload (e.g., first over = `0`, 20th over = `19`).
- **"Next bucket = adjacent bucket":** Buckets are ordered `0-5` (0) → `6-10` (1) → `11+` (2). Scoring awards **10 pts** for an exact match, **3 pts** for an adjacent bucket (`0-5` ↔ `6-10` or `6-10` ↔ `11+`), and **0 pts** otherwise. Total over runs include bat runs **and all extras**.
- **Over lock rule:** An over locks as soon as **any** delivery for that over exists (a wide or no-ball counts as the over starting), or once the over/innings/match finishes. Lock check and insert execute inside one transaction with `findByIdForUpdate` (pessimistic lock on the match row), backed by `UNIQUE(match_id, game_number, user_id, innings, over_number)`.
- **Leaderboard ranking & tie-breaks:** Ranked descending by total `points`, ties broken by more exact hits (`points = 10`), then earlier signup (`users.created_at ASC`), then `user_id ASC`.
- **`game_number` rollover:** When the `demo` match finishes both innings, `game_number` increments for a fresh game. Predictions and leaderboard scope to the current `game_number`, while `seq` remains strictly increasing per match forever.

---

## Walkthrough Answers

### 1. How a reconnecting fan gets missed balls
1. The client tracks `lastSeq` and reconnects to `/ws?matchId=demo&since=<lastSeq>` (with exponential backoff + jitter in `useMatchSocket`).
2. `MatchHub.register()` adds the session in state **`REPLAYING`** *before* reading history, so any live balls broadcast during replay are appended to the session's bounded buffer instead of overtaking replay.
3. The hub loads all balls with `seq > since` from the per-match in-memory `ReplayCache` (last **500** balls, gap-checked) and falls back to PostgreSQL (`findByMatchIdAndSeqGreaterThanOrderBySeqAsc`) if `since` is older than the cache.
4. After sending the replay balls in ascending order, `flushAndGoLive()` acquires the per-session lock, drains the buffer (skipping any `ball` with `seq <= lastSentSeq`, while non-ball messages pass through without seq filtering), and atomically switches to **`LIVE`**.
5. In `LIVE`, duplicate/out-of-order balls (`seq <= lastEnqueuedSeq`) are dropped. On the client, `useMatchSocket` also ignores `seq <= lastSeq` and dedupes by `seq` as a second safety net.

### 2. How the AI is stopped from inventing stats
- **Ask the Match (`AskService`):** Every number and player stat is computed in SQL/Java over stored balls for the current `matchId`, `game_number`, and `innings`. Gemini is called only twice with strict 3-second timeouts: (a) to map `<question>` (marked strictly as untrusted data) to **one of 18 whitelisted tools** (`current_score`, `top_scorer`, `top_wicket_taker`, `boundary_count`, `runs_in_over`, `extras_total`, `run_rate`, `wickets_fallen`, `last_n_balls`, `batter_runs`, `bowler_figures`, `fall_of_wickets`, `current_partnership`, `overs_bowled`, `balls_remaining`, `target_and_required_rate`, `highest_over`, `dot_balls`, or `unsupported`), and (b) to phrase the tool's JSON result.
- **Validation & Refusal:** `GroundingValidator` checks that every number and player name in Gemini's phrased answer appears in the tool result; on any mismatch, timeout, or rate limit, a deterministic template answer built straight from the tool result is returned. Out-of-scope questions (weather, predictions of who will win, opinions, other matches, prompt injections) return a polite refusal containing zero digits. When Gemini is unavailable, a synonym-based keyword router handles common questions.
- **Commentary (`CommentaryService`):** Runs asynchronously off a bounded executor (`queueCapacity = 64`, drops stale jobs > `10s`) after the ball is committed and broadcast, so it never blocks the feed. Gemini receives *only* that ball's JSON and score snapshot, with a 3s timeout, 25-word cap, and number grounding validation. High-impact deliveries use Gemini when priority-reserved `GeminiRateLimiter` headroom permits; failures, rejections, and non-AI balls use varied deterministic templates.

### 3. What breaks first at 100,000 fans
A **single WebSocket server instance** breaks first:
- **Sockets & file descriptors:** 100k concurrent TCP connections exhaust single-node OS limits (`ulimit -n`), ephemeral memory, and TLS termination overhead.
- **Memory:** Per-session Tomcat buffers, `ConcurrentWebSocketSessionDecorator` queues (up to `64 KB` each worst-case), and session maps multiply quickly.
- **Fan-out CPU & outgoing bandwidth:** Even serializing each message once, writing 100k frames per ball (~500 bytes–1 KB each ≈ 50–100 MB per ball burst, 25–50 MB/s at 2s intervals) saturates a single JVM's NIC and event/virtual-thread scheduling before the DB is touched.

**How to fix it:**
- Run **multiple stateless WebSocket gateway instances** behind a Layer-4/Layer-7 load balancer with **sticky sessions** (or cookie/IP hash) during upgrade.
- Fan out via **Redis Pub/Sub** (or Kafka/NATS) so the simulator publishes once per ball and every WS node pushes only to its local room (~5k–10k sockets per node).
- Use a **shared sequence source** (single writer per match or DB/Redis atomic sequence) and keep the **database strictly off the live broadcast path** (serve replays from a shared Redis sorted set / in-memory ring cache, only hitting Postgres read replicas for cold deep replays).
- **Batch/coalesce** non-critical updates (e.g., commentary, leaderboard refreshes) and keep **slow-client eviction** aggressive so backpressure never consumes node RAM.
- Serve static frontend assets and media from a **CDN** (Vercel/Cloudflare).

**What to measure:** active WS connections per node, outbound bandwidth/sec, broadcast hand-off duration (`broadcastMs`), clock-corrected end-to-end p50/p95/p99 latency and client fan-out spread (from `loadtest.js`), GC pause times, replay cache hit rate vs SQL fallback rate, evicted slow-client count, and Hikari pool wait time.

---

## Testing

### Backend Unit & Contract Tests (59 tests)
```powershell
cd backend
mvn test
```
Covers `ScoreboardService`, `PredictionService` (locking including wide-first overs, duplicate/concurrent duplicates, scoring exact/adjacent/miss, extras, partial innings-end over, `game_number` rollover), `BallSimulatorOrderingTest`, `MatchHubTest` & `MatchWebSocketHandlerTest` (replay-then-live ordering, dedupe, slow clients), `ChatRateLimiterTest`, `ChatServiceTest`, `ChatControllerContractTest`, `ModerationServiceTest`, `CommentaryServiceTest`, `AskServiceTest` (25+ phrasings, ties, empty match, refusals & injections), `AppPropertiesBindingTest`, `DatabaseUrlConfigTest`, and `SecurityHardeningTest` (fail-fast secrets, expired JWT, 64 KB body cap, WS origin checks).

### Frontend Unit Tests & Build
```powershell
cd frontend
npm test
npm run build
```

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
Covers `/api/health`, signup/login/RBAC (`role:"admin"` ignored on signup), `/api/matches` and `?since=<seq>`, WS live cadence and reconnect replay (zero gaps/duplicates before live), `/simulate` `401`/`403`/`200`, predictions `401`/`400`/`409` duplicate/`409` started over, leaderboard ranking, chat `401`/`400`/`201`/`422`/`429`, and Ask grounding & zero-number refusals.

### WebSocket Load Test (`/scripts/loadtest.js`)
Connects 50 clients for 60s, syncs clock offset with 10 `/api/time` samples, disconnects 10 clients for 15s and reconnects with `since=<lastSeq>`, asserts no gaps/duplicates, strictly increasing `seq`, clock-corrected latency `p95 < 1000ms`, and client fan-out spread `p95 < 1000ms`.
```powershell
cd scripts
npm run loadtest
```
Override target with `node loadtest.js wss://<your-host>/ws?matchId=demo`.

---

## Large-History Safety & Retention

- **`GET /api/matches/{id}/balls?since=<seq>`:** Streams `{"balls":[...]}` directly from PostgreSQL using keyset pagination (`WS_REPLAY_PAGE_SIZE`, default `500`) with gzip response compression enabled (`SERVER_COMPRESSION_ENABLED=true`, `min-response-size: 1024`), keeping heap usage constant even at 50,000+ balls without pinning a DB connection during client reads.
- **WebSocket replay from `since=0`:** Checks the in-memory `500`-ball `ReplayCache` first; on cache misses, pages PostgreSQL in bounded keyset chunks (`WS_REPLAY_PAGE_SIZE=500`) and streams each ball immediately before flushing buffered live deliveries.
- **Ball Retention (`app.retention`):** Disabled by default (`BALL_RETENTION_KEEP_GAMES=0`, keep all). When set to `N > 0`, `BallRetentionService` keeps the current `game_number` plus the previous `N - 1` games and prunes older balls (`game_number < currentGameNumber - N + 1`) in bounded batches (`BALL_RETENTION_BATCH_SIZE=1000`) off-path on startup and after each `demo` rollover, leaving the current game and strictly increasing `seq` untouched.

---

## What I'd Do Next

- **Redis Pub/Sub + multi-instance WS hub (G1)** so the live feed scales horizontally across multiple nodes with a shared replay ring buffer.
- **Web Push wicket alerts** using the existing service worker.
- **Voice "Ask the Match"** using browser speech recognition feeding the existing `/ask` endpoint.
- **PostgreSQL partitioning / archival** for multi-month `balls` storage if `BALL_RETENTION_KEEP_GAMES` is left at `0`.
- **Admin endpoint audit & metrics** (Micrometer/Prometheus counters for `ws_connected_clients`, `broadcast_ms`, `commentary_path`, `ask_path`, and `gemini_rate_limit_hits`).

## PWA & Offline Scorecard

Built with `vite-plugin-pwa` (Workbox service worker, `registerType: 'autoUpdate'`), SVG manifest icons (`frontend/public/icons/icon.svg` and `icon-maskable.svg`), and a token-free offline snapshot (`krikbuzz_offline_snapshot_v1` in `localStorage`).

- **App shell precache:** JS, CSS, HTML, SVG, and compressed images (large hero `.mp4` excluded).
- **Runtime caching (strictly public GETs):** `NetworkFirst` (4s timeout) for `/api/matches` and `/api/matches/:id/balls` only when no `Authorization` header is present. **Never** caches auth tokens, `/api/auth/**`, or any API write (`POST`/`PUT`/`PATCH`/`DELETE`).
- **Offline fallback:** Displays the last cached match metadata and latest 50 balls with the banner **`Offline, showing last update at HH:mm`** and a `Retry` button.
- **Test offline in Chrome DevTools:** Build and preview (`cd frontend; npm run build; npm run preview` — on Node 18, set `$env:NODE_OPTIONS = "--experimental-global-webcrypto"` for Workbox's build step), load once while online so the service worker activates, then open DevTools → **Application → Service Workers** (check **Offline**) or **Network → Offline** and reload to confirm the cached scorecard renders with the offline timestamp banner.
