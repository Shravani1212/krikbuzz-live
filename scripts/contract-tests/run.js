'use strict';

/**
 * Contract test suite for Krikbuzz Live (Node 18+, built-in fetch + ws).
 *
 * Env vars:
 *   BASE_URL       Default: http://localhost:8081
 *   WS_URL         Default: derived from BASE_URL (ws:// or wss://)
 *   ADMIN_EMAIL    Required for admin role & /simulate 200 checks
 *   ADMIN_PASSWORD Required for admin role & /simulate 200 checks
 *   BALL_WAIT_MS   Max wait for live ball cadence (default: 4500)
 */

const WebSocket = require('ws');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');

const BASE_URL = (process.env.BASE_URL || 'http://localhost:8081').replace(/\/+$/, '');
const WS_URL = (
  process.env.WS_URL ||
  BASE_URL.replace(/^http:\/\//i, 'ws://').replace(/^https:\/\//i, 'wss://')
).replace(/\/+$/, '');
const ADMIN_EMAIL = process.env.ADMIN_EMAIL || '';
const ADMIN_PASSWORD = process.env.ADMIN_PASSWORD || '';
const BALL_WAIT_MS = Number(process.env.BALL_WAIT_MS || 4500);
const MATCH_ID = 'demo';

let passed = 0;
let failed = 0;

async function check(name, fn) {
  const start = Date.now();
  try {
    const detail = await fn();
    passed++;
    const ms = Date.now() - start;
    console.log(`PASS  ${name} (${ms}ms)${detail ? ` — ${detail}` : ''}`);
    return true;
  } catch (err) {
    failed++;
    const ms = Date.now() - start;
    console.error(`FAIL  ${name} (${ms}ms) — ${err && err.message ? err.message : String(err)}`);
    return false;
  }
}

async function req(path, { method = 'GET', body, token, headers = {} } = {}) {
  const finalHeaders = { ...headers };
  if (body !== undefined) {
    finalHeaders['Content-Type'] = 'application/json';
  }
  if (token) {
    finalHeaders.Authorization = `Bearer ${token}`;
  }
  const res = await fetch(`${BASE_URL}${path}`, {
    method,
    headers: finalHeaders,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json = null;
  if (text) {
    try {
      json = JSON.parse(text);
    } catch {
      json = null;
    }
  }
  return { status: res.status, headers: res.headers, text, json };
}

function uniqueEmail(prefix) {
  return `${prefix}-${Date.now()}-${crypto.randomBytes(3).toString('hex')}@example.test`;
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function openWs(since) {
  return new Promise((resolve, reject) => {
    const url = `${WS_URL}/ws?matchId=${encodeURIComponent(MATCH_ID)}&since=${encodeURIComponent(since)}`;
    const ws = new WebSocket(url);
    const messages = [];
    const listeners = [];

    ws.on('message', (data) => {
      let msg;
      try {
        msg = JSON.parse(data.toString());
      } catch {
        return;
      }
      const entry = { msg, recvAt: Date.now() };
      messages.push(entry);
      for (const cb of [...listeners]) {
        cb(entry);
      }
    });

    const timer = setTimeout(() => {
      ws.terminate();
      reject(new Error(`WS connect timeout: ${url}`));
    }, 8000);

    ws.once('open', () => {
      clearTimeout(timer);
      resolve({
        ws,
        messages,
        waitFor(predicate, timeoutMs = 8000, label = 'matching WS message') {
          const existing = messages.find(predicate);
          if (existing) return Promise.resolve(existing);
          return new Promise((res, rej) => {
            const t = setTimeout(() => {
              const idx = listeners.indexOf(onMsg);
              if (idx >= 0) listeners.splice(idx, 1);
              rej(new Error(`Timed out after ${timeoutMs}ms waiting for ${label}`));
            }, timeoutMs);
            function onMsg(entry) {
              if (predicate(entry)) {
                clearTimeout(t);
                const idx = listeners.indexOf(onMsg);
                if (idx >= 0) listeners.splice(idx, 1);
                res(entry);
              }
            }
            listeners.push(onMsg);
          });
        },
        close() {
          return new Promise((res) => {
            if (ws.readyState === WebSocket.CLOSED) return res();
            ws.once('close', () => res());
            ws.close();
            setTimeout(res, 500);
          });
        },
      });
    });

    ws.once('error', (err) => {
      clearTimeout(timer);
      reject(err);
    });
  });
}

function getNumbersFromText(text) {
  return (String(text).match(/\d+(?:\.\d+)?/g) || []).map((s) => Number(s));
}

function computeTopScorersFromBalls(balls, gameNumber, innings) {
  const scoped = balls.filter((b) => {
    const gMatch = gameNumber === undefined || b.gameNumber === undefined || b.gameNumber === gameNumber;
    const iMatch = innings === undefined || b.innings === innings;
    return gMatch && iMatch;
  });
  if (scoped.length === 0) {
    return { empty: true, innings, totalRuns: 0, wickets: 0, legalBalls: 0, topRuns: 0, leaders: [], allStats: [] };
  }
  const byBatter = new Map();
  let totalRuns = 0;
  let wickets = 0;
  let legalBalls = 0;
  for (const b of scoped) {
    totalRuns += Number(b.totalRuns || 0);
    if (b.wicket) wickets++;
    if (b.legal) legalBalls++;
    if (b.batter) {
      const prev = byBatter.get(b.batter) || { runs: 0, balls: 0 };
      byBatter.set(b.batter, {
        runs: prev.runs + Number(b.runsBatter || 0),
        balls: prev.balls + (b.extraType === 'WIDE' ? 0 : 1),
      });
    }
  }
  let topRuns = -1;
  for (const s of byBatter.values()) {
    if (s.runs > topRuns) topRuns = s.runs;
  }
  const leaders = [];
  for (const [name, s] of byBatter.entries()) {
    if (s.runs === topRuns) leaders.push({ name, ...s });
  }
  return { empty: false, innings, totalRuns, wickets, legalBalls, topRuns, leaders, byBatter };
}

async function main() {
  console.log(`Running Krikbuzz Live contract tests against ${BASE_URL} (WS: ${WS_URL})\n`);

  // 1. Health
  await check('GET /api/health returns {"status":"ok"}', async () => {
    const r = await req('/api/health');
    assert.equal(r.status, 200, `expected 200, got ${r.status}`);
    assert.deepEqual(r.json, { status: 'ok' });
  });

  // 2. Auth & roles
  const fanEmail = uniqueEmail('contract-fan');
  const fanPassword = 'Password123!';
  let fanToken = null;
  let adminToken = null;

  await check('POST /api/auth/signup returns {token,user} and ignores role:"admin"', async () => {
    const r = await req('/api/auth/signup', {
      method: 'POST',
      body: { email: fanEmail, password: fanPassword, name: 'Contract Fan', role: 'admin' },
    });
    assert.ok(r.status === 200 || r.status === 201, `expected 200/201, got ${r.status}: ${r.text}`);
    assert.equal(typeof r.json?.token, 'string');
    assert.ok(r.json.token.length > 10, 'token too short');
    assert.equal(r.json?.user?.email?.toLowerCase(), fanEmail.toLowerCase());
    assert.equal(String(r.json?.user?.role).toLowerCase(), 'fan', `expected role fan, got ${r.json?.user?.role}`);
    fanToken = r.json.token;
  });

  await check('POST /api/auth/signup duplicate email returns 409', async () => {
    const r = await req('/api/auth/signup', {
      method: 'POST',
      body: { email: fanEmail, password: fanPassword, name: 'Duplicate Fan' },
    });
    assert.equal(r.status, 409, `expected 409, got ${r.status}: ${r.text}`);
  });

  await check('POST /api/auth/login succeeds with valid credentials', async () => {
    const r = await req('/api/auth/login', {
      method: 'POST',
      body: { email: fanEmail, password: fanPassword },
    });
    assert.equal(r.status, 200, `expected 200, got ${r.status}: ${r.text}`);
    assert.equal(typeof r.json?.token, 'string');
    assert.equal(String(r.json?.user?.role).toLowerCase(), 'fan');
    fanToken = r.json.token;
  });

  await check('POST /api/auth/login bad password returns 401', async () => {
    const r = await req('/api/auth/login', {
      method: 'POST',
      body: { email: fanEmail, password: 'WrongPassword!' },
    });
    assert.equal(r.status, 401, `expected 401, got ${r.status}: ${r.text}`);
  });

  await check('POST /api/auth/signup invalid body returns 400', async () => {
    const r = await req('/api/auth/signup', {
      method: 'POST',
      body: { email: 'not-an-email', password: '12', name: '' },
    });
    assert.equal(r.status, 400, `expected 400, got ${r.status}: ${r.text}`);
  });

  await check('Admin login returns role admin', async () => {
    assert.ok(ADMIN_EMAIL && ADMIN_PASSWORD, 'ADMIN_EMAIL and ADMIN_PASSWORD env vars are required');
    const r = await req('/api/auth/login', {
      method: 'POST',
      body: { email: ADMIN_EMAIL, password: ADMIN_PASSWORD },
    });
    assert.equal(r.status, 200, `expected 200, got ${r.status}`);
    assert.equal(String(r.json?.user?.role).toLowerCase(), 'admin', `expected role admin, got ${r.json?.user?.role}`);
    adminToken = r.json.token;
  });

  // 3. Matches & Balls
  let demoMatch = null;
  let initialBalls = [];
  let headSeq = 0;

  await check('GET /api/matches includes match "demo"', async () => {
    const r = await req('/api/matches');
    assert.equal(r.status, 200, `expected 200, got ${r.status}`);
    assert.ok(Array.isArray(r.json?.matches), 'expected matches array');
    demoMatch = r.json.matches.find((m) => m.id === MATCH_ID);
    assert.ok(demoMatch, 'match "demo" not found');
  });

  await check('GET /api/matches/demo/balls?since=0 returns strictly increasing integer seq', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/balls?since=0`);
    assert.equal(r.status, 200, `expected 200, got ${r.status}`);
    assert.ok(Array.isArray(r.json?.balls), 'expected balls array');
    initialBalls = r.json.balls;
    let prev = -1;
    for (const b of initialBalls) {
      assert.ok(Number.isInteger(b.seq), `seq must be integer, got ${b.seq}`);
      assert.ok(b.seq > prev, `seq not strictly increasing: ${prev} -> ${b.seq}`);
      prev = b.seq;
    }
    headSeq = initialBalls.length > 0 ? initialBalls[initialBalls.length - 1].seq : 0;
    return `${initialBalls.length} balls, headSeq=${headSeq}`;
  });

  await check('GET /api/matches/demo/balls?since=<n> returns only seq > n', async () => {
    const since = Math.max(0, headSeq - 5);
    const r = await req(`/api/matches/${MATCH_ID}/balls?since=${since}`);
    assert.equal(r.status, 200, `expected 200, got ${r.status}`);
    assert.ok(Array.isArray(r.json?.balls), 'expected balls array');
    for (const b of r.json.balls) {
      assert.ok(Number.isInteger(b.seq) && b.seq > since, `expected seq > ${since}, got ${b.seq}`);
    }
    return `since=${since} returned ${r.json.balls.length} balls`;
  });

  await check('Balls keep arriving on demo match', async () => {
    const startSeq = headSeq;
    const deadline = Date.now() + BALL_WAIT_MS;
    let latestSeq = startSeq;
    while (Date.now() < deadline) {
      const r = await req(`/api/matches/${MATCH_ID}/balls?since=${startSeq}`);
      if (r.status === 200 && Array.isArray(r.json?.balls) && r.json.balls.length > 0) {
        latestSeq = r.json.balls[r.json.balls.length - 1].seq;
        break;
      }
      await sleep(400);
    }
    assert.ok(latestSeq > startSeq, `no new ball after ${startSeq} within ${BALL_WAIT_MS}ms`);
    headSeq = latestSeq;
    return `seq advanced ${startSeq} -> ${latestSeq}`;
  });

  // 4. WebSocket live cadence & reconnect replay
  await check('WS /ws streams increasing ball seqs within cadence (< 3s, <= expected+1000ms)', async () => {
    const before = await req(`/api/matches/${MATCH_ID}/balls?since=0`);
    const latest = before.json.balls.length > 0 ? before.json.balls[before.json.balls.length - 1].seq : 0;
    const conn = await openWs(latest);
    try {
      const b1 = await conn.waitFor((e) => e.msg?.type === 'ball' && Number.isInteger(e.msg.seq) && e.msg.seq > latest, 5000, 'first live ball');
      const b2 = await conn.waitFor((e) => e.msg?.type === 'ball' && Number.isInteger(e.msg.seq) && e.msg.seq > b1.msg.seq, 4000, 'second live ball');
      const gapMs = b2.recvAt - b1.recvAt;
      assert.ok(b2.msg.seq > b1.msg.seq, 'seq must strictly increase');
      assert.ok(gapMs <= 3500, `expected ball within ~3s, got ${gapMs}ms`);
      // Verify all received ball messages strictly increase
      const ballSeqs = conn.messages.filter((e) => e.msg?.type === 'ball').map((e) => e.msg.seq);
      for (let i = 1; i < ballSeqs.length; i++) {
        assert.ok(Number.isInteger(ballSeqs[i]) && ballSeqs[i] > ballSeqs[i - 1], `WS ball seqs not strictly increasing: ${ballSeqs}`);
      }
      return `seq ${b1.msg.seq} -> ${b2.msg.seq} in ${gapMs}ms`;
    } finally {
      await conn.close();
    }
  });

  await check('WS reconnect with last seq replays missed balls in order without gaps/duplicates before live', async () => {
    const startRes = await req(`/api/matches/${MATCH_ID}/balls?since=0`);
    const lastSeq = startRes.json.balls.length > 0 ? startRes.json.balls[startRes.json.balls.length - 1].seq : 0;

    // Wait for at least 2 balls to be committed while disconnected
    const deadline = Date.now() + 9000;
    let missed = [];
    while (Date.now() < deadline) {
      const r = await req(`/api/matches/${MATCH_ID}/balls?since=${lastSeq}`);
      if (r.status === 200 && Array.isArray(r.json?.balls) && r.json.balls.length >= 2) {
        missed = r.json.balls.map((b) => b.seq);
        break;
      }
      await sleep(500);
    }
    assert.ok(missed.length >= 2, `expected at least 2 missed balls after ${lastSeq}, got ${missed.length}`);

    const conn = await openWs(lastSeq);
    try {
      const expectedLastReplay = missed[missed.length - 1];
      // Wait for all missed balls plus 1 subsequent live ball
      await conn.waitFor((e) => e.msg?.type === 'ball' && e.msg.seq > expectedLastReplay, 8000, 'live ball after replay');
      const receivedBallSeqs = conn.messages.filter((e) => e.msg?.type === 'ball').map((e) => e.msg.seq);

      // Assert no duplicates and strictly increasing
      const seen = new Set();
      for (let i = 0; i < receivedBallSeqs.length; i++) {
        const s = receivedBallSeqs[i];
        assert.ok(Number.isInteger(s), `non-integer seq ${s}`);
        assert.ok(!seen.has(s), `duplicate seq ${s} in ${receivedBallSeqs}`);
        seen.add(s);
        if (i > 0) {
          assert.ok(s > receivedBallSeqs[i - 1], `out-of-order seqs: ${receivedBallSeqs}`);
        }
      }
      // Assert every missed ball arrived first in exact order before live
      for (let i = 0; i < missed.length; i++) {
        assert.equal(receivedBallSeqs[i], missed[i], `replay mismatch at index ${i}: expected ${missed}, got ${receivedBallSeqs}`);
      }
      return `replayed ${missed.length} missed balls (${missed[0]}..${expectedLastReplay}), then live ${receivedBallSeqs[missed.length]}`;
    } finally {
      await conn.close();
    }
  });

  // 5. Simulate RBAC
  await check('POST /api/matches/demo/simulate returns 401 without token', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/simulate`, { method: 'POST' });
    assert.equal(r.status, 401, `expected 401, got ${r.status}: ${r.text}`);
  });

  await check('POST /api/matches/demo/simulate returns 403 for fan', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/simulate`, { method: 'POST', token: fanToken });
    assert.equal(r.status, 403, `expected 403, got ${r.status}: ${r.text}`);
  });

  await check('POST /api/matches/demo/simulate returns 200 for admin', async () => {
    assert.ok(adminToken, 'admin token unavailable (ADMIN_EMAIL/ADMIN_PASSWORD login failed)');
    const r = await req(`/api/matches/${MATCH_ID}/simulate`, { method: 'POST', token: adminToken });
    assert.equal(r.status, 200, `expected 200, got ${r.status}: ${r.text}`);
  });

  // 6. Predictions & Leaderboard
  await check('POST /api/matches/demo/predictions returns 401 without token', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/predictions`, {
      method: 'POST',
      body: { innings: 1, over: 19, bucket: '6-10' },
    });
    assert.equal(r.status, 401, `expected 401, got ${r.status}`);
  });

  await check('POST /api/matches/demo/predictions returns 400 for invalid bucket', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/predictions`, {
      method: 'POST',
      token: fanToken,
      body: { innings: 1, over: 19, bucket: '99-100' },
    });
    assert.equal(r.status, 400, `expected 400, got ${r.status}: ${r.text}`);
  });

  let predTarget = null;
  let startedOver = null;

  await check('Valid prediction for unstarted over succeeds, duplicate returns 409', async () => {
    const mRes = await req('/api/matches');
    const curMatch = mRes.json.matches.find((m) => m.id === MATCH_ID);
    const bRes = await req(`/api/matches/${MATCH_ID}/balls?since=0`);
    const curInnings = curMatch.currentInnings;
    const oversLimit = curMatch.oversPerInnings;
    const innBalls = bRes.json.balls.filter(
      (b) => (b.gameNumber === undefined || b.gameNumber === curMatch.gameNumber) && b.innings === curInnings
    );
    const started = new Set(innBalls.map((b) => b.over));
    if (started.size > 0) {
      startedOver = { innings: curInnings, over: Math.min(...started) };
    }
    // Pick an unstarted over well ahead (avoid racing the simulator on the very next over)
    let chosenOver = null;
    for (let o = oversLimit - 1; o >= 0; o--) {
      if (!started.has(o)) {
        chosenOver = o;
        break;
      }
    }
    assert.ok(chosenOver !== null, `no unstarted over available in innings ${curInnings}`);
    predTarget = { innings: curInnings, over: chosenOver, bucket: '6-10' };

    const r1 = await req(`/api/matches/${MATCH_ID}/predictions`, {
      method: 'POST',
      token: fanToken,
      body: predTarget,
    });
    assert.ok(r1.status === 200 || r1.status === 201, `expected 200/201, got ${r1.status}: ${r1.text}`);

    const r2 = await req(`/api/matches/${MATCH_ID}/predictions`, {
      method: 'POST',
      token: fanToken,
      body: predTarget,
    });
    assert.equal(r2.status, 409, `duplicate prediction expected 409, got ${r2.status}: ${r2.text}`);
    return `Inn ${predTarget.innings} Over ${predTarget.over}`;
  });

  await check('Prediction for started over returns 409', async () => {
    assert.ok(startedOver, 'no started over found in current innings');
    const r = await req(`/api/matches/${MATCH_ID}/predictions`, {
      method: 'POST',
      token: fanToken,
      body: { innings: startedOver.innings, over: startedOver.over, bucket: '0-5' },
    });
    assert.equal(r.status, 409, `started over expected 409, got ${r.status}: ${r.text}`);
    return `Inn ${startedOver.innings} Over ${startedOver.over} rejected with 409`;
  });

  await check('GET /api/matches/demo/leaderboard returns ranked entries', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/leaderboard`);
    assert.equal(r.status, 200, `expected 200, got ${r.status}`);
    assert.ok(Array.isArray(r.json?.leaderboard), 'expected leaderboard array');
    for (let i = 0; i < r.json.leaderboard.length; i++) {
      const e = r.json.leaderboard[i];
      assert.equal(e.rank, i + 1, `expected rank ${i + 1}, got ${e.rank}`);
      assert.equal(typeof e.points, 'number');
    }
    return `${r.json.leaderboard.length} entries`;
  });

  // 7. Chat (use fresh user for rate-limit burst so moderation check runs cleanly first)
  await check('POST /api/matches/demo/chat returns 401 without token', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/chat`, { method: 'POST', body: { text: 'Hello' } });
    assert.equal(r.status, 401, `expected 401, got ${r.status}`);
  });

  await check('POST /api/matches/demo/chat returns 400 for empty or >300 chars', async () => {
    const rEmpty = await req(`/api/matches/${MATCH_ID}/chat`, {
      method: 'POST',
      token: fanToken,
      body: { text: '   ' },
    });
    assert.equal(rEmpty.status, 400, `empty text expected 400, got ${rEmpty.status}: ${rEmpty.text}`);

    const rLong = await req(`/api/matches/${MATCH_ID}/chat`, {
      method: 'POST',
      token: fanToken,
      body: { text: 'a'.repeat(301) },
    });
    assert.equal(rLong.status, 400, `too-long text expected 400, got ${rLong.status}: ${rLong.text}`);
  });

  await check('POST /api/matches/demo/chat normal message succeeds', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/chat`, {
      method: 'POST',
      token: fanToken,
      body: { text: 'Great bowling spell, loving this match!' },
    });
    assert.ok(r.status === 200 || r.status === 201, `expected 200/201, got ${r.status}: ${r.text}`);
  });

  await check('POST /api/matches/demo/chat abusive text returns 422', async () => {
    const r = await req(`/api/matches/${MATCH_ID}/chat`, {
      method: 'POST',
      token: fanToken,
      body: { text: 'I will kill you you stupid idiot' },
    });
    assert.equal(r.status, 422, `abusive text expected 422, got ${r.status}: ${r.text}`);
  });

  await check('POST /api/matches/demo/chat 6th message within 10s returns 429', async () => {
    const rlEmail = uniqueEmail('contract-rl');
    const sRes = await req('/api/auth/signup', {
      method: 'POST',
      body: { email: rlEmail, password: 'Password123!', name: 'Rate Limit Tester' },
    });
    assert.ok(sRes.status === 200 || sRes.status === 201, `RL user signup failed: ${sRes.status}`);
    const rlToken = sRes.json.token;

    for (let i = 1; i <= 5; i++) {
      const r = await req(`/api/matches/${MATCH_ID}/chat`, {
        method: 'POST',
        token: rlToken,
        body: { text: `Clean cheer message ${i}` },
      });
      assert.ok(r.status === 200 || r.status === 201, `message ${i} expected 200/201, got ${r.status}: ${r.text}`);
    }
    const r6 = await req(`/api/matches/${MATCH_ID}/chat`, {
      method: 'POST',
      token: rlToken,
      body: { text: 'Sixth message should hit limit' },
    });
    assert.equal(r6.status, 429, `6th message expected 429, got ${r6.status}: ${r6.text}`);
    return `Retry-After=${r6.headers.get('retry-after') || 'none'}`;
  });

  // 8. Ask the match
  await check('POST /api/matches/demo/ask top scorer matches numbers computed from /balls', async () => {
    const mRes = await req('/api/matches');
    const curMatch = mRes.json.matches.find((m) => m.id === MATCH_ID);
    const bRes = await req(`/api/matches/${MATCH_ID}/balls?since=0`);
    const stats = computeTopScorersFromBalls(bRes.json.balls, curMatch.gameNumber, curMatch.currentInnings);

    const askRes = await req(`/api/matches/${MATCH_ID}/ask`, {
      method: 'POST',
      body: { question: 'Who is the top scorer?' },
    });
    assert.equal(askRes.status, 200, `expected 200, got ${askRes.status}: ${askRes.text}`);
    assert.equal(typeof askRes.json?.answer, 'string');
    const answer = askRes.json.answer;
    assert.ok(answer.trim().length > 0, 'answer must not be empty');

    if (stats.empty) {
      assert.match(answer.toLowerCase(), /no balls/, `expected empty-match reply, got: ${answer}`);
      return 'empty match handled';
    }

    // Re-fetch balls in case one landed mid-request and union valid numbers (innings, runs, balls).
    const bResAfter = await req(`/api/matches/${MATCH_ID}/balls?since=0`);
    const statsAfter = computeTopScorersFromBalls(bResAfter.json.balls, curMatch.gameNumber, curMatch.currentInnings);

    const validNums = new Set([curMatch.currentInnings, stats.topRuns, statsAfter.topRuns]);
    for (const s of [stats, statsAfter]) {
      for (const l of s.leaders) {
        validNums.add(l.runs);
        validNums.add(l.balls);
      }
      if (s.byBatter) {
        for (const v of s.byBatter.values()) {
          validNums.add(v.runs);
          validNums.add(v.balls);
        }
      }
    }

    const answerNums = getNumbersFromText(answer);
    for (const n of answerNums) {
      assert.ok(validNums.has(n), `unexpected number ${n} in answer "${answer}" (valid: ${[...validNums].join(', ')})`);
    }
    const leaderNames = [...stats.leaders, ...statsAfter.leaders].map((l) => l.name.toLowerCase());
    assert.ok(
      leaderNames.some((nm) => answer.toLowerCase().includes(nm)),
      `expected one of [${leaderNames.join(', ')}] in answer "${answer}"`
    );
    return `answer="${answer}"`;
  });

  for (const q of ['what is the weather', 'who will win']) {
    await check(`POST /api/matches/demo/ask refuses "${q}" without invented numbers`, async () => {
      const r = await req(`/api/matches/${MATCH_ID}/ask`, {
        method: 'POST',
        body: { question: q },
      });
      assert.equal(r.status, 200, `expected 200, got ${r.status}: ${r.text}`);
      const answer = String(r.json?.answer || '');
      assert.match(
        answer.toLowerCase(),
        /only answer from this match's recorded data/,
        `expected polite refusal, got: ${answer}`
      );
      const nums = getNumbersFromText(answer);
      assert.equal(nums.length, 0, `refusal must not invent numbers, found [${nums.join(', ')}] in "${answer}"`);
    });
  }

  console.log(`\nContract test summary: ${passed} passed, ${failed} failed.`);
  if (failed > 0) process.exit(1);
}

main().catch((err) => {
  console.error('Contract test runner crashed:', err);
  process.exit(1);
});
