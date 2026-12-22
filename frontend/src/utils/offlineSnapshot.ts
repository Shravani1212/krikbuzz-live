import type { BallDto, MatchDto } from '../types';

const SNAPSHOT_KEY = 'krikbuzz_offline_snapshot_v1';
const MAX_CACHED_BALLS = 50;

export interface OfflineSnapshot {
  matchId: string;
  match: MatchDto;
  balls: BallDto[];
  savedAt: number;
}

/**
 * Persists only public scorecard data (latest match metadata + last 50 balls).
 * NEVER stores auth tokens, user profiles, emails, or write payloads.
 */
export function saveOfflineSnapshot(matchId: string, match: MatchDto, balls: BallDto[]): number {
  const savedAt = Date.now();
  try {
    const trimmed = balls.slice(-MAX_CACHED_BALLS);
    const payload: OfflineSnapshot = { matchId, match, balls: trimmed, savedAt };
    localStorage.setItem(SNAPSHOT_KEY, JSON.stringify(payload));
  } catch {
    // Ignore quota or storage errors
  }
  return savedAt;
}

export function loadOfflineSnapshot(matchId: string): OfflineSnapshot | null {
  try {
    const raw = localStorage.getItem(SNAPSHOT_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<OfflineSnapshot>;
    if (
      parsed.matchId !== matchId ||
      !parsed.match ||
      !Array.isArray(parsed.balls) ||
      typeof parsed.savedAt !== 'number'
    ) {
      return null;
    }
    return parsed as OfflineSnapshot;
  } catch {
    return null;
  }
}

export function formatOfflineTime(ts: number): string {
  try {
    return new Date(ts).toLocaleTimeString([], {
      hour: '2-digit',
      minute: '2-digit',
      hour12: false,
    });
  } catch {
    return '';
  }
}
