import type { BallDto } from '../types';

export interface BatterStat {
  name: string;
  runs: number;
  balls: number; // legal balls only
  strikeRate: number;
  onStrike: boolean;
}

export interface BowlerStat {
  name: string;
  legalBalls: number;
  overs: string;
  maidens: number;
  runs: number;
  wickets: number;
  figures: string; // overs-maidens-runs-wickets
}

export interface ThisOverSummary {
  overNumber: number;
  legalSlots: BallDto[];
  extras: BallDto[];
  runs: number;
  wickets: number;
}

export interface OverChartPoint {
  over: number;
  runs: number;
  wickets: number;
}

export interface WormPoint {
  over: number;
  innings1?: number;
  innings2?: number;
}

export function formatOvers(legalBalls: number): string {
  const safe = Math.max(0, legalBalls);
  return `${Math.floor(safe / 6)}.${safe % 6}`;
}

/**
 * Derives up to 2 active (not-out) batters from the current innings' stored balls.
 * Uses legal balls only for balls faced and strike rate.
 */
export function computeActiveBatters(inningsBalls: BallDto[]): BatterStat[] {
  if (inningsBalls.length === 0) return [];

  const stats = new Map<string, { runs: number; legalBalls: number; out: boolean; lastSeq: number }>();
  for (const b of inningsBalls) {
    const entry = stats.get(b.batter) ?? { runs: 0, legalBalls: 0, out: false, lastSeq: 0 };
    entry.runs += b.runsBatter;
    if (b.legal) entry.legalBalls += 1;
    if (b.wicket) entry.out = true;
    entry.lastSeq = b.seq;
    stats.set(b.batter, entry);
  }

  const lastBall = inningsBalls[inningsBalls.length - 1];
  const active = Array.from(stats.entries())
    .filter(([, s]) => !s.out)
    .sort((a, b) => b[1].lastSeq - a[1].lastSeq)
    .slice(0, 2);

  return active.map(([name, s]) => ({
    name,
    runs: s.runs,
    balls: s.legalBalls,
    strikeRate: s.legalBalls > 0 ? Math.round((s.runs * 1000) / s.legalBalls) / 10 : 0,
    onStrike: name === lastBall.batter && !lastBall.wicket,
  }));
}

/**
 * Derives bowling figures (overs-maidens-runs-wickets) for the current bowler.
 * Overs and maidens count legal balls only.
 */
export function computeCurrentBowlerFigures(inningsBalls: BallDto[]): BowlerStat | null {
  if (inningsBalls.length === 0) return null;
  const bowlerName = inningsBalls[inningsBalls.length - 1].bowler;

  let legalBalls = 0;
  let runs = 0;
  let wickets = 0;
  const overMap = new Map<number, { legal: number; totalRuns: number }>();

  for (const b of inningsBalls) {
    if (b.bowler !== bowlerName) continue;
    runs += b.totalRuns;
    if (b.legal) legalBalls += 1;
    if (b.wicket) wickets += 1;

    const ov = overMap.get(b.over) ?? { legal: 0, totalRuns: 0 };
    if (b.legal) ov.legal += 1;
    ov.totalRuns += b.totalRuns;
    overMap.set(b.over, ov);
  }

  let maidens = 0;
  for (const ov of overMap.values()) {
    if (ov.legal === 6 && ov.totalRuns === 0) {
      maidens += 1;
    }
  }

  const overs = formatOvers(legalBalls);
  return {
    name: bowlerName,
    legalBalls,
    overs,
    maidens,
    runs,
    wickets,
    figures: `${overs}-${maidens}-${runs}-${wickets}`,
  };
}

/**
 * Returns the 6 legal-ball slots and separate extras chips for the current over.
 */
export function computeThisOver(inningsBalls: BallDto[]): ThisOverSummary {
  if (inningsBalls.length === 0) {
    return { overNumber: 0, legalSlots: [], extras: [], runs: 0, wickets: 0 };
  }
  const latestOver = inningsBalls[inningsBalls.length - 1].over;
  const overBalls = inningsBalls.filter((b) => b.over === latestOver);

  const legalSlots: BallDto[] = [];
  const extras: BallDto[] = [];
  let runs = 0;
  let wickets = 0;

  for (const b of overBalls) {
    runs += b.totalRuns;
    if (b.wicket) wickets += 1;
    if (b.legal) {
      if (legalSlots.length < 6) {
        legalSlots.push(b);
      }
    } else {
      extras.push(b);
    }
  }

  return { overNumber: latestOver, legalSlots, extras, runs, wickets };
}

export function computeRunsPerOver(inningsBalls: BallDto[]): OverChartPoint[] {
  const byOver = new Map<number, OverChartPoint>();
  for (const b of inningsBalls) {
    const pt = byOver.get(b.over) ?? { over: b.over, runs: 0, wickets: 0 };
    pt.runs += b.totalRuns;
    if (b.wicket) pt.wickets += 1;
    byOver.set(b.over, pt);
  }
  return Array.from(byOver.values()).sort((a, b) => a.over - b.over);
}

export function computeWormData(gameBalls: BallDto[]): {
  points: WormPoint[];
  innings1Total: number;
  innings2Total: number;
  hasInnings2: boolean;
} {
  const inn1 = computeRunsPerOver(gameBalls.filter((b) => b.innings === 1));
  const inn2 = computeRunsPerOver(gameBalls.filter((b) => b.innings === 2));

  const cum1 = new Map<number, number>();
  let sum1 = 0;
  for (const p of inn1) {
    sum1 += p.runs;
    cum1.set(p.over, sum1);
  }

  const cum2 = new Map<number, number>();
  let sum2 = 0;
  for (const p of inn2) {
    sum2 += p.runs;
    cum2.set(p.over, sum2);
  }

  const allOvers = Array.from(new Set([...cum1.keys(), ...cum2.keys()])).sort((a, b) => a - b);
  const points: WormPoint[] = allOvers.map((over) => ({
    over,
    innings1: cum1.get(over),
    innings2: cum2.get(over),
  }));

  return {
    points,
    innings1Total: sum1,
    innings2Total: sum2,
    hasInnings2: inn2.length > 0,
  };
}
