#!/usr/bin/env node
'use strict';

const WebSocket = require('ws');

const BASE_URL = process.argv[2] || process.env.WS_URL || 'ws://localhost:8081/ws?matchId=demo';
const TOTAL_CLIENTS = Number(process.env.CLIENTS || 50);
const DURATION_MS = Number(process.env.DURATION_MS || 60_000);
const DISCONNECT_COUNT = Number(process.env.DISCONNECT_COUNT || 10);
const DISCONNECT_AFTER_MS = Number(process.env.DISCONNECT_AFTER_MS || 15_000);
const DISCONNECT_DURATION_MS = Number(process.env.DISCONNECT_DURATION_MS || 15_000);
const MAX_LATENCY_MS = Number(process.env.MAX_LATENCY_MS || 1000);

const parsedWsUrl = new URL(BASE_URL);
const MATCH_ID = parsedWsUrl.searchParams.get('matchId') || 'demo';
const HTTP_BASE = `${parsedWsUrl.protocol === 'wss:' ? 'https:' : 'http:'}//${parsedWsUrl.host}`;

const CLOCK_SYNC_SAMPLES = 10;

const clients = [];
const liveReceivesBySeq = new Map();
const distinctErrors = [];
const distinctErrorSet = new Set();
let clockOffsetMs = 0;
let bestRttMs = 0;
let finished = false;

function recordError(err) {
  if (finished) return;
  const message = err && err.message ? err.message : String(err);
  if (!distinctErrorSet.has(message) && distinctErrors.length < 3) {
    distinctErrorSet.add(message);
    distinctErrors.push(message);
  }
}

function buildWsUrl(since) {
  const url = new URL(BASE_URL);
  url.searchParams.set('matchId', MATCH_ID);
  url.searchParams.set('since', String(since));
  return url.toString();
}

function percentile(sorted, p) {
  if (sorted.length === 0) return 0;
  const idx = Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1);
  return sorted[idx];
}

async function syncClock() {
  let best = null;
  for (let i = 0; i < CLOCK_SYNC_SAMPLES; i++) {
    const t0 = Date.now();
    const res = await fetch(`${HTTP_BASE}/api/time`);
    if (!res.ok) {
      throw new Error(`GET /api/time failed with HTTP ${res.status}`);
    }
    const body = await res.json();
    const t1 = Date.now();
    if (typeof body.serverTs !== 'number') {
      throw new Error(`GET /api/time returned invalid serverTs: ${JSON.stringify(body)}`);
    }
    const rtt = t1 - t0;
    // offset = serverTs - clientMidpoint  =>  serverTime = clientTime + offset
    const offset = body.serverTs - (t0 + t1) / 2;
    if (!best || rtt < best.rtt) {
      best = { offset, rtt };
    }
  }
  return best;
}

async function fetchHeadSeq(matchId) {
  const res = await fetch(`${HTTP_BASE}/api/matches`);
  if (!res.ok) {
    throw new Error(`GET /api/matches failed with HTTP ${res.status}`);
  }
  const body = await res.json();
  const match = Array.isArray(body.matches) ? body.matches.find((m) => m.id === matchId) : null;
  if (match && Number.isInteger(match.lastSeq)) {
    return match.lastSeq;
  }

  // Fallback: inspect /balls if lastSeq is missing from /api/matches
  const ballsRes = await fetch(`${HTTP_BASE}/api/matches/${encodeURIComponent(matchId)}/balls?since=0`);
  if (!ballsRes.ok) {
    throw new Error(`GET /api/matches/${matchId}/balls failed with HTTP ${ballsRes.status}`);
  }
  const ballsBody = await ballsRes.json();
  const list = Array.isArray(ballsBody.balls) ? ballsBody.balls : [];
  return list.length > 0 ? list[list.length - 1].seq : 0;
}

function createClientState(id) {
  return {
    id,
    ws: null,
    seqs: [],
    seen: new Set(),
    lastSeq: 0,
    liveThresholdSeq: 0, // Measure latency ONLY for seq > liveThresholdSeq
    duplicates: 0,
    outOfOrder: 0,
    gaps: 0,
    errors: 0,
    wasDisconnected: false,
    reconnecting: false,
    reconnected: false,
    disconnectedAt: 0,
    reconnectHeadSeq: null,
    reconnectStartedAt: 0,
    catchUpMs: null,
    caughtUp: false,
    replayedSeqs: [],
    liveLatencies: [],
  };
}

function checkContiguous(startExclusive, endInclusive, received) {
  const expectedCount = Math.max(0, endInclusive - startExclusive);
  if (received.length !== expectedCount) {
    return { ok: false, reason: `expected ${expectedCount} replayed balls (${startExclusive + 1}..${endInclusive}), got ${received.length}` };
  }
  for (let i = 0; i < expectedCount; i++) {
    const expected = startExclusive + 1 + i;
    if (received[i] !== expected) {
      return { ok: false, reason: `expected seq ${expected}, got ${received[i]}` };
    }
  }
  return { ok: true, reason: '' };
}

async function connectClient(state, isReconnect) {
  let headSeq;
  try {
    headSeq = await fetchHeadSeq(MATCH_ID);
  } catch (err) {
    state.errors += 1;
    recordError(`Head fetch failed: ${err.message}`);
    return;
  }

  let since;
  if (isReconnect) {
    since = state.disconnectedAt;
    state.reconnectHeadSeq = headSeq;
    state.reconnectStartedAt = Date.now();
    state.liveThresholdSeq = Math.max(state.liveThresholdSeq, headSeq);
    if (headSeq <= state.disconnectedAt) {
      state.caughtUp = true;
      state.catchUpMs = 0;
    }
  } else {
    since = headSeq;
    state.lastSeq = headSeq;
    state.liveThresholdSeq = headSeq;
  }

  const ws = new WebSocket(buildWsUrl(since));
  state.ws = ws;

  ws.on('open', () => {
    if (isReconnect) {
      state.reconnecting = false;
      state.reconnected = true;
      if (state.caughtUp && state.catchUpMs === 0) {
        state.catchUpMs = Date.now() - state.reconnectStartedAt;
      }
    }
  });

  ws.on('message', (raw) => {
    const receiveTs = Date.now();
    let msg;
    try {
      msg = JSON.parse(raw.toString());
    } catch (err) {
      state.errors += 1;
      recordError(`JSON parse error: ${err.message}`);
      return;
    }

    if (msg.type !== 'ball') return;

    const seq = msg.seq;
    if (!Number.isInteger(seq)) {
      state.errors += 1;
      recordError(`Invalid ball seq: ${JSON.stringify(msg.seq)}`);
      return;
    }

    if (state.seen.has(seq)) {
      state.duplicates += 1;
    } else {
      state.seen.add(seq);
    }

    if (state.seqs.length > 0) {
      const prev = state.seqs[state.seqs.length - 1];
      if (seq <= prev) {
        state.outOfOrder += 1;
      } else if (seq > prev + 1) {
        state.gaps += seq - prev - 1;
      }
    }

    state.seqs.push(seq);
    if (seq > state.lastSeq) {
      state.lastSeq = seq;
    }

    // If a frame arrives while closing for disconnect, advance disconnectedAt so we don't ask to replay it.
    if (state.reconnecting && !isReconnect && seq > state.disconnectedAt) {
      state.disconnectedAt = seq;
    }

    // Track reconnect replay separately from live latency.
    if (isReconnect && state.reconnectHeadSeq !== null) {
      if (seq > state.disconnectedAt && seq <= state.reconnectHeadSeq) {
        state.replayedSeqs.push(seq);
      }
      if (!state.caughtUp && seq >= state.reconnectHeadSeq) {
        state.caughtUp = true;
        state.catchUpMs = receiveTs - state.reconnectStartedAt;
      }
    }

    // Measure latency and fan-out spread ONLY for genuinely live balls (seq strictly above connect/reconnect head).
    if (seq > state.liveThresholdSeq) {
      let arr = liveReceivesBySeq.get(seq);
      if (!arr) {
        arr = [];
        liveReceivesBySeq.set(seq, arr);
      }
      arr.push(receiveTs);

      if (typeof msg.serverTs === 'number') {
        // Convert client receiveTs to server clock using offset = serverTs - (t0+t1)/2.
        const correctedLatency = (receiveTs + clockOffsetMs) - msg.serverTs;
        state.liveLatencies.push(correctedLatency);
      }
    }
  });

  ws.on('error', (err) => {
    state.errors += 1;
    recordError(`WebSocket error: ${err.message || String(err)}`);
  });
}

function summarizeCounts(values) {
  if (values.length === 0) return 'none';
  const sorted = [...values].sort((a, b) => a - b);
  const sum = sorted.reduce((acc, v) => acc + v, 0);
  const avg = (sum / sorted.length).toFixed(1);
  return `min=${sorted[0]}, avg=${avg}, max=${sorted[sorted.length - 1]}`;
}

function printReport() {
  finished = true;
  for (const c of clients) {
    if (c.ws && c.ws.readyState === WebSocket.OPEN) {
      c.ws.close(1000, 'Load test complete');
    }
  }

  let totalBalls = 0;
  let totalDuplicates = 0;
  let totalGaps = 0;
  let totalOutOfOrder = 0;
  let totalErrors = 0;
  let reconnectedOk = 0;
  let caughtUpOk = 0;
  let replayGapFailures = 0;
  let totalReplayedBalls = 0;
  const replayGapDetails = [];
  const catchUpTimes = [];
  const allLatencies = [];
  const steadySampleCounts = [];
  const reconnectedSampleCounts = [];

  for (const c of clients) {
    totalBalls += c.seqs.length;
    totalDuplicates += c.duplicates;
    totalGaps += c.gaps;
    totalOutOfOrder += c.outOfOrder;
    totalErrors += c.errors;
    allLatencies.push(...c.liveLatencies);

    if (c.wasDisconnected) {
      reconnectedSampleCounts.push(c.liveLatencies.length);
      if (c.reconnected) reconnectedOk += 1;
      if (c.caughtUp) {
        caughtUpOk += 1;
        if (c.catchUpMs !== null) catchUpTimes.push(c.catchUpMs);
      }
      if (c.reconnectHeadSeq !== null) {
        totalReplayedBalls += c.replayedSeqs.length;
        const check = checkContiguous(c.disconnectedAt, c.reconnectHeadSeq, c.replayedSeqs);
        if (!check.ok) {
          replayGapFailures += 1;
          if (replayGapDetails.length < 3) {
            replayGapDetails.push(`client ${c.id}: ${check.reason}`);
          }
        }
      } else {
        replayGapFailures += 1;
      }
    } else {
      steadySampleCounts.push(c.liveLatencies.length);
    }
  }

  allLatencies.sort((a, b) => a - b);
  catchUpTimes.sort((a, b) => a - b);

  const fanoutSpreads = [];
  for (const times of liveReceivesBySeq.values()) {
    if (times.length < 2) continue;
    let minTs = times[0];
    let maxTs = times[0];
    for (let i = 1; i < times.length; i++) {
      if (times[i] < minTs) minTs = times[i];
      if (times[i] > maxTs) maxTs = times[i];
    }
    fanoutSpreads.push(maxTs - minTs);
  }
  fanoutSpreads.sort((a, b) => a - b);

  const p50 = percentile(allLatencies, 50);
  const p95 = percentile(allLatencies, 95);
  const max = allLatencies.length > 0 ? allLatencies[allLatencies.length - 1] : 0;

  const spreadP50 = percentile(fanoutSpreads, 50);
  const spreadP95 = percentile(fanoutSpreads, 95);
  const spreadMax = fanoutSpreads.length > 0 ? fanoutSpreads[fanoutSpreads.length - 1] : 0;

  const cuP50 = percentile(catchUpTimes, 50);
  const cuP95 = percentile(catchUpTimes, 95);
  const cuMax = catchUpTimes.length > 0 ? catchUpTimes[catchUpTimes.length - 1] : 0;

  const expectedReconnects = Math.min(DISCONNECT_COUNT, TOTAL_CLIENTS);
  const checks = [
    { name: 'Received balls > 0', pass: totalBalls > 0, detail: `${totalBalls} total ball messages` },
    { name: 'Measured live latency samples > 0', pass: allLatencies.length > 0, detail: `${allLatencies.length} live samples (replay excluded)` },
    { name: 'No duplicate seqs', pass: totalDuplicates === 0, detail: `${totalDuplicates} duplicates` },
    { name: 'No gaps in seqs', pass: totalGaps === 0, detail: `${totalGaps} missing balls` },
    { name: 'Strictly increasing seqs', pass: totalOutOfOrder === 0, detail: `${totalOutOfOrder} out-of-order` },
    { name: `Corrected live latency p95 < ${MAX_LATENCY_MS}ms`, pass: allLatencies.length > 0 && p95 < MAX_LATENCY_MS, detail: `p50=${p50.toFixed(1)}ms p95=${p95.toFixed(1)}ms max=${max.toFixed(1)}ms` },
    { name: `Fan-out spread p95 < ${MAX_LATENCY_MS}ms`, pass: fanoutSpreads.length > 0 && spreadP95 < MAX_LATENCY_MS, detail: `${fanoutSpreads.length} seqs: p50=${spreadP50}ms p95=${spreadP95}ms max=${spreadMax}ms` },
    { name: `Reconnected clients (${expectedReconnects})`, pass: reconnectedOk === expectedReconnects, detail: `${reconnectedOk}/${expectedReconnects}` },
    { name: 'Reconnected clients caught up to live head', pass: caughtUpOk === expectedReconnects, detail: `${caughtUpOk}/${expectedReconnects} (p50=${cuP50}ms p95=${cuP95}ms max=${cuMax}ms)` },
    { name: 'Replayed seqs contiguous (no gaps)', pass: replayGapFailures === 0, detail: `${totalReplayedBalls} replayed balls, ${replayGapFailures} failures` },
    { name: 'No socket/parse/fetch errors', pass: totalErrors === 0, detail: `${totalErrors} errors` },
  ];

  console.log('\n=== Krikbuzz Live WebSocket Load Test Report ===');
  console.log(`WS Target: ${BASE_URL} | HTTP Head: ${HTTP_BASE}/api/matches`);
  console.log(`Clock sync (${CLOCK_SYNC_SAMPLES} samples): offset=${clockOffsetMs.toFixed(1)}ms (server - client), bestRTT=${bestRttMs}ms`);
  console.log(`Clients: ${TOTAL_CLIENTS} | Duration: ${DURATION_MS / 1000}s | Disconnect: ${expectedReconnects} for ${DISCONNECT_DURATION_MS / 1000}s`);
  console.log(`Live samples/client (steady ${steadySampleCounts.length}): ${summarizeCounts(steadySampleCounts)}`);
  console.log(`Live samples/client (reconnected ${reconnectedSampleCounts.length}): ${summarizeCounts(reconnectedSampleCounts)}`);
  console.log('------------------------------------------------');
  let allPassed = true;
  for (const check of checks) {
    console.log(`[${check.pass ? 'PASS' : 'FAIL'}] ${check.name} (${check.detail})`);
    if (!check.pass) allPassed = false;
  }
  if (replayGapDetails.length > 0) {
    console.log('Replay gap details:');
    for (const d of replayGapDetails) {
      console.log(`  - ${d}`);
    }
  }
  if (distinctErrors.length > 0) {
    console.log('First distinct errors:');
    for (const e of distinctErrors) {
      console.log(`  - ${e}`);
    }
  }
  console.log('------------------------------------------------');
  console.log(`RESULT: ${allPassed ? 'PASS' : 'FAIL'}\n`);
  process.exit(allPassed ? 0 : 1);
}

async function main() {
  try {
    const sync = await syncClock();
    clockOffsetMs = sync.offset;
    bestRttMs = sync.rtt;
    console.log(`Clock sync (${CLOCK_SYNC_SAMPLES} samples): offset=${clockOffsetMs.toFixed(1)}ms, bestRTT=${bestRttMs}ms`);
  } catch (err) {
    console.error(`Clock sync failed: ${err.message}`);
    process.exit(1);
  }

  console.log(`Fetching head seq from ${HTTP_BASE}/api/matches and connecting ${TOTAL_CLIENTS} clients for ${DURATION_MS / 1000}s...`);
  for (let i = 0; i < TOTAL_CLIENTS; i++) {
    const state = createClientState(i);
    clients.push(state);
    connectClient(state, false);
  }

  setTimeout(() => {
    const count = Math.min(DISCONNECT_COUNT, clients.length);
    console.log(`Disconnecting ${count} clients for ${DISCONNECT_DURATION_MS / 1000}s...`);
    for (let i = 0; i < count; i++) {
      const c = clients[i];
      c.wasDisconnected = true;
      c.reconnecting = true;
      c.disconnectedAt = c.lastSeq;
      if (c.ws && (c.ws.readyState === WebSocket.OPEN || c.ws.readyState === WebSocket.CONNECTING)) {
        c.ws.close(1000, 'Simulated network drop');
      }
    }

    setTimeout(() => {
      console.log(`Reconnecting ${count} clients with their last seq...`);
      for (let i = 0; i < count; i++) {
        connectClient(clients[i], true);
      }
    }, DISCONNECT_DURATION_MS);
  }, DISCONNECT_AFTER_MS);

  setTimeout(printReport, DURATION_MS);
}

main();
