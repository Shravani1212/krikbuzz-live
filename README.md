# Krikbuzz Live

Real-time cricket match centre with Spring Boot (Java 21), PostgreSQL/Flyway, native WebSockets, predictions & leaderboard.

## Predictions & Over Numbering

- **`over` is 0-indexed** (`0` through `oversPerInnings - 1`), matching the `"over"` field in every `"ball"` REST/WebSocket payload.
  - Example: in a 20-over innings, the first over is `over: 0` and the last over is `over: 19`.
- **Allowed buckets:** `"0-5"`, `"6-10"`, `"11+"` (anything else returns HTTP `400`).
- **Locking:** An over locks as soon as **any** delivery of that over is recorded (including a wide or no-ball), or once the over/innings has finished. Locked/past overs return `409` with `{"code":"OVER_LOCKED"}`.
- **One prediction per fan per over:** Enforced by `UNIQUE(match_id, game_number, user_id, innings, over_number)` returning `409` with `{"code":"ALREADY_PREDICTED"}`.
- **Scoring assumption (`"next bucket = adjacent bucket"`):**
  - Buckets are ordered `0-5` (0) → `6-10` (1) → `11+` (2).
  - When an over completes (6 legal balls, or innings ends with a partial over), total runs include bat runs **and all extras** for that over.
  - **10 points** for the exact bucket, **3 points** for an adjacent bucket (`0-5` ↔ `6-10` or `6-10` ↔ `11+`), **0 points** otherwise.
  - Scoring is idempotent (`points IS NULL` only) and runs **after** the completing ball is broadcast over WebSocket.
- **Game rollover:** Predictions and the leaderboard are scoped to the match's current `game_number`, while `seq` remains strictly increasing per match forever.

## AI Commentary & Ask the Match

- **`POST /api/matches/{id}/ask`** `{ "question": "..." }` is **public** (no auth required) so fans can query live stats right away. It returns `{"answer": "..."}`.
  - Questions are routed to a 13-tool whitelist backed by stored balls for the current `game_number` and `innings` (with a keyword-router fallback if Gemini is unavailable or rate-limited).
  - Final answers are validated so every number and name comes from the tool result; otherwise a deterministic template answer is returned.
- **Commentary** runs asynchronously off a bounded queue (`app.commentary.*`) using a shared Gemini token bucket (`app.gemini.max-rpm`, default `10`) where Moderation and Ask keep priority headroom. Stale jobs older than `10s` and full-queue overflows fall back to deterministic templates.

## Frontend (`/frontend`)

Mobile-first React + Vite + TypeScript + Tailwind web client with dark pitch theme, sticky scoreboard, keyboard-operable tabs (`Live`, `Predict`, `Leaderboard`, `Chat`, `Ask`), auto-reconnecting `useMatchSocket(matchId)` hook, and SPA routing config (`frontend/vercel.json`).

**Environment variables** (see `frontend/.env.example`):
- `VITE_API_URL` (default: `http://localhost:8081`)
- `VITE_WS_URL` (default: `ws://localhost:8081`)

**Run locally:**
```powershell
cd frontend
npm install
npm run dev
```

**Production build (Vercel):**
```powershell
cd frontend
npm run build
```

## Contract Tests (`/scripts/contract-tests`)

Runs end-to-end contract checks against a live backend (`Node 18+`, built-in `fetch`, and `ws` already installed in `scripts/node_modules`). Prints a `PASS`/`FAIL` line per check and exits non-zero on any failure.

```powershell
cd scripts
$env:BASE_URL = "http://localhost:8081"
$env:WS_URL = "ws://localhost:8081"
$env:ADMIN_EMAIL = "<your-admin-email>"
$env:ADMIN_PASSWORD = "<your-admin-password>"
npm run contract-tests
```

Covers `/api/health`, signup/login/RBAC (including ignoring `role:"admin"` on signup), `/api/matches` and `?since=<seq>` monotonicity, WebSocket live cadence and reconnect replay (no gaps/duplicates before live), `/simulate` RBAC (`401`/`403`/`200`), predictions (`401`/`400`/`409` duplicate/`409` started over) and leaderboard ranking, chat (`401`/`400`/`201`/`422` moderation/`429` rate limit), and Ask grounding & zero-number refusals.
