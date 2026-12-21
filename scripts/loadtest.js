#!/usr/bin/env node
'use strict';

const WebSocket = require('ws');

const BASE_URL = process.argv[2] || process.env.WS_URL || 'ws://localhost:8081/ws?matchId=demo&since=0';
const TOTAL_CLIENTS = Number(process.env.CLIENTS || 50);
const DURATION_MS = Number(process.env.DURATION_MS || 60_000);
const DISCONNECT_COUNT = Number(process.env.DISCONNECT_COUNT || 10);
const DISCONNECT_AFTER_MS = Number(process.env.DISCONNECT_AFTER_MS || 15_000);
const DISCONNECT_DURATION_MS = Number(process.env.DISCONNECT_DURATION_MS || 15_000);
const MAX_LATENCY_MS = Number(process.env.MAX_LATENCY_MS || 1000);

function buildUrl(base, since) {
  const url = new URL(base);
  if (typeof since === 'number') {
    url.searchParams.set('since', String(since));
  }
  return url.toString();
}

function percentile(sorted, p) {
  if (sorted.length === 0) return 0;
  const idx = Math.min(sorted.length - 1, Math.ceil((p / 100) * sorted.length) - 1);
  return sorted[idx];
}

const clients = [];
const firstSeenLiveAt = new Map();
let finished = false;

function createClientState(id) {
  return {
    id,
    ws: null,
    seqs: [],
    seen: new Set(),
    lastSeq: 0,
    duplicates: 0,
    outOfOrder: 0,
    gaps: 0,
    errors: 0,
    reconnected: false,
    reconnecting: false,
    disconnectedAt: null,
    liveLatencies: [],
    connectOpenedAt: 0,
  };
}

function connectClient(state, sinceOverride) {
  const url = buildUrl(BASE_URL, sinceOverride);
  const ws = new WebSocket(url);
  state.ws = ws;

  ws.on('open', () => {
    state.connectOpenedAt = Date.now();
    if (state.reconnecting) {
      state.reconnecting = false;
      state.reconnected = true;
    }
  });

  ws.on('message', (raw) => {
    const receiveTs = Date.now();
    let msg;
    try {
      msg = JSON.parse(raw.toString());
    } catch {
      state.errors += 1;
      return;
    }

    if (msg.type !== 'ball') return;

    const seq = msg.seq;
    if (!Number.isInteger(seq)) {
      state.errors += 1;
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
    if (state.reconnecting && seq > state.disconnectedAt) {
      state.disconnectedAt = seq;
    }

    // Measure live latency (skip initial replay catch-up burst right after connect/reconnect).
    if (typeof msg.serverTs === 'number') {
      const isInitialCatchup = receiveTs - state.connectOpenedAt < 1000;
      const firstSeen = firstSeenLiveAt.get(seq);
      const isOldCachedBall = firstSeen !== undefined && receiveTs - firstSeen > 2000;
      if (!isInitialCatchup && !isOldCachedBall) {
        if (firstSeen === undefined) {
          firstSeenLiveAt.set(seq, receiveTs);
        }
        state.liveLatencies.push(receiveTs - msg.serverTs);
      }
    }
  });

  ws.on('error', () => {
    if (!finished) {
      state.errors += 1;
    }
  });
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
  const allLatencies = [];

  for (const c of clients) {
    totalBalls += c.seqs.length;
    totalDuplicates += c.duplicates;
    totalGaps += c.gaps;
    totalOutOfOrder += c.outOfOrder;
    totalErrors += c.errors;
    if (c.reconnected) reconnectedOk += 1;
    for (const l of c.liveLatencies) {
      allLatencies.push(l);
    }
  }

  allLatencies.sort((a, b) => a - b);
  const p50 = percentile(allLatencies, 50);
  const p95 = percentile(allLatencies, 95);
  const max = allLatencies.length > 0 ? allLatencies[allLatencies.length - 1] : 0;

  const expectedReconnects = Math.min(DISCONNECT_COUNT, TOTAL_CLIENTS);
  const checks = [
    { name: 'Received balls > 0', pass: totalBalls > 0, detail: `${totalBalls} total ball messages` },
    { name: 'Measured live latency samples > 0', pass: allLatencies.length > 0, detail: `${allLatencies.length} samples` },
    { name: 'No duplicate seqs', pass: totalDuplicates === 0, detail: `${totalDuplicates} duplicates` },
    { name: 'No gaps in seqs', pass: totalGaps === 0, detail: `${totalGaps} missing balls` },
    { name: 'Strictly increasing seqs', pass: totalOutOfOrder === 0, detail: `${totalOutOfOrder} out-of-order` },
    { name: `Max live latency < ${MAX_LATENCY_MS}ms`, pass: allLatencies.length > 0 && max < MAX_LATENCY_MS, detail: `p50=${p50}ms p95=${p95}ms max=${max}ms` },
    { name: `Reconnected clients (${expectedReconnects})`, pass: reconnectedOk === expectedReconnects, detail: `${reconnectedOk}/${expectedReconnects}` },
    { name: 'No socket/parse errors', pass: totalErrors === 0, detail: `${totalErrors} errors` },
  ];

  console.log('\n=== Krikbuzz Live WebSocket Load Test Report ===');
  console.log(`Target: ${BASE_URL}`);
  console.log(`Clients: ${TOTAL_CLIENTS} | Duration: ${DURATION_MS / 1000}s | Disconnect: ${expectedReconnects} for ${DISCONNECT_DURATION_MS / 1000}s`);
  console.log('------------------------------------------------');
  let allPassed = true;
  for (const check of checks) {
    console.log(`[${check.pass ? 'PASS' : 'FAIL'}] ${check.name} (${check.detail})`);
    if (!check.pass) allPassed = false;
  }
  console.log('------------------------------------------------');
  console.log(`RESULT: ${allPassed ? 'PASS' : 'FAIL'}\n`);
  process.exit(allPassed ? 0 : 1);
}

console.log(`Connecting ${TOTAL_CLIENTS} clients to ${BASE_URL} for ${DURATION_MS / 1000}s...`);
for (let i = 0; i < TOTAL_CLIENTS; i++) {
  const state = createClientState(i);
  clients.push(state);
  connectClient(state);
}

setTimeout(() => {
  const count = Math.min(DISCONNECT_COUNT, clients.length);
  console.log(`Disconnecting ${count} clients for ${DISCONNECT_DURATION_MS / 1000}s...`);
  for (let i = 0; i < count; i++) {
    const c = clients[i];
    c.reconnecting = true;
    c.disconnectedAt = c.lastSeq;
    if (c.ws && (c.ws.readyState === WebSocket.OPEN || c.ws.readyState === WebSocket.CONNECTING)) {
      c.ws.close(1000, 'Simulated network drop');
    }
  }

  setTimeout(() => {
    console.log(`Reconnecting ${count} clients with their last seq...`);
    for (let i = 0; i < count; i++) {
      const c = clients[i];
      connectClient(c, c.disconnectedAt);
    }
  }, DISCONNECT_DURATION_MS);
}, DISCONNECT_AFTER_MS);

setTimeout(printReport, DURATION_MS);
