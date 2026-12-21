You are building "Krikbuzz Live" per SPEC.md. Follow the API contract in SPEC.md exactly.

STACK
- Backend: Java 21, Spring Boot 3.x, Maven, Spring Web, Spring Security (stateless JWT),
  Spring Data JPA, Flyway migrations, PostgreSQL, native WebSockets
  (TextWebSocketHandler at /ws, NOT STOMP), Bean Validation, JUnit 5, Testcontainers.
- Frontend: React + Vite + TypeScript + Tailwind. No SSR needed.
- AI: Google Gemini via REST (java.net.http.HttpClient). Model name from env GEMINI_MODEL,
  key from env GEMINI_API_KEY. Never hardcode keys.
- Deploy: backend Dockerfile on Render, frontend on Vercel.

ENV VARS
DATABASE_URL (convert Render's postgres:// URL to jdbc:postgresql:// in config code),
JWT_SECRET, ADMIN_EMAIL, ADMIN_PASSWORD (seed an admin at startup), GEMINI_API_KEY,
GEMINI_MODEL, CORS_ORIGINS, BALL_INTERVAL_MS (default 2000), OVERS_PER_INNINGS
(default 20), PORT.

NON-NEGOTIABLE RULES
1. Every ball has an integer seq, strictly increasing per match, enforced by a
   UNIQUE(match_id, seq) constraint. Never reuse or skip a seq.
2. Scoreboard (runs, wickets, overs, run rate) is derived from stored balls. Overs count
   LEGAL balls only (wides/no-balls are runs but not legal balls). Display overs as "12.3".
   Run rate = runs / (legalBalls / 6), guard divide-by-zero.
3. Roles (fan/admin) are enforced on the server. Signup ignores any "role" in the body.
   BCrypt passwords. 401 = no/bad token, 403 = wrong role, 400 = validation,
   409 = duplicate.
4. The live path never waits on AI. Insert ball -> broadcast ball -> (async) commentary.
5. The LLM never produces numbers. All stats come from code/SQL. The LLM only phrases
   verified results or classifies text.
6. Serialize each ball to JSON once and send the same string to all sockets.
7. Every endpoint returns JSON errors in the form {"error": "...", "code": "..."}.
8. Write unit tests for scoring logic and contract tests for every endpoint.
   Commit after every phase with a clear message.
9. WebSocket message types: "ball" (has integer "seq"), "commentary", "chat",
   "leaderboard", "innings_summary". Only balls use type "ball".