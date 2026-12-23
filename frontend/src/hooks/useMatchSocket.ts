import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api } from '../api';
import { WS_URL } from '../config';
import { loadOfflineSnapshot, saveOfflineSnapshot } from '../utils/offlineSnapshot';
import type {
  BallDto,
  ChatMessageDto,
  ConnectionStatus,
  InningsSummaryDto,
  LeaderboardEntry,
  MatchDto,
  Scoreboard,
  WsChatMessage,
  WsCommentaryMessage,
  WsInningsSummaryMessage,
  WsLeaderboardMessage,
} from '../types';

export interface DerivedScoreboard {
  runs: number;
  wickets: number;
  legalBalls: number;
  overs: string;
  runRate: number;
  innings1Runs: number | null;
  target: number | null;
  requiredRunRate: number | null;
  currentBatter: string | null;
  currentBowler: string | null;
}

export interface LastScoredOver {
  innings: number;
  over: number;
  actualRuns: number;
  actualBucket: string;
}

function deriveScoreboard(balls: BallDto[], match: MatchDto | null): DerivedScoreboard {
  const gameNumber = match?.gameNumber ?? (balls.length > 0 ? balls[balls.length - 1].gameNumber : 1);
  const currentInnings = match?.currentInnings ?? (balls.length > 0 ? balls[balls.length - 1].innings : 1);
  const oversLimit = match?.oversPerInnings ?? 20;

  const gameBalls = balls.filter((b) => b.gameNumber === gameNumber);
  const innings1Balls = gameBalls.filter((b) => b.innings === 1);
  const activeBalls = gameBalls.filter((b) => b.innings === currentInnings);

  let runs = 0;
  let wickets = 0;
  let legalBalls = 0;
  for (const b of activeBalls) {
    runs += b.totalRuns;
    if (b.wicket) wickets += 1;
    if (b.legal) legalBalls += 1;
  }

  const lastActive = activeBalls.length > 0 ? activeBalls[activeBalls.length - 1] : null;
  const fallbackSb: Scoreboard | undefined = match?.scoreboard;
  if (activeBalls.length === 0 && fallbackSb) {
    runs = fallbackSb.runs;
    wickets = fallbackSb.wickets;
    legalBalls = fallbackSb.legalBalls;
  }

  const overs = `${Math.floor(legalBalls / 6)}.${legalBalls % 6}`;
  const runRate = legalBalls > 0 ? Math.round(((runs * 6) / legalBalls) * 100) / 100 : 0;

  let innings1Runs: number | null = null;
  let target: number | null = null;
  let requiredRunRate: number | null = null;
  if (currentInnings === 2) {
    innings1Runs = innings1Balls.reduce((sum, b) => sum + b.totalRuns, 0);
    target = innings1Runs + 1;
    const remainingRuns = Math.max(0, target - runs);
    const remainingBalls = Math.max(0, oversLimit * 6 - legalBalls);
    if (remainingBalls > 0 && remainingRuns > 0) {
      requiredRunRate = Math.round(((remainingRuns * 6) / remainingBalls) * 100) / 100;
    } else if (remainingRuns === 0) {
      requiredRunRate = 0;
    }
  }

  return {
    runs,
    wickets,
    legalBalls,
    overs,
    runRate,
    innings1Runs,
    target,
    requiredRunRate,
    currentBatter: lastActive?.batter ?? null,
    currentBowler: lastActive?.bowler ?? null,
  };
}

function mergeSortedBalls(existing: BallDto[], incoming: BallDto[], pendingCommentary: Map<number, string>): BallDto[] {
  const bySeq = new Map<number, BallDto>();
  for (const b of existing) {
    bySeq.set(b.seq, b);
  }
  for (const raw of incoming) {
    const prev = bySeq.get(raw.seq);
    const commentary = raw.commentary ?? prev?.commentary ?? pendingCommentary.get(raw.seq) ?? null;
    if (commentary) pendingCommentary.delete(raw.seq);
    bySeq.set(raw.seq, { ...raw, commentary });
  }
  return Array.from(bySeq.values()).sort((a, b) => a.seq - b.seq);
}

const WAKE_BANNER_DELAY_MS = 3_000;
const INITIAL_RETRY_TIMEOUT_MS = 150_000;
const INITIAL_BALLS_WINDOW = 50;

export function useMatchSocket(matchId: string) {
  const [match, setMatch] = useState<MatchDto | null>(null);
  const [balls, setBalls] = useState<BallDto[]>([]);
  const [leaderboard, setLeaderboard] = useState<LeaderboardEntry[]>([]);
  const [lastScoredOver, setLastScoredOver] = useState<LastScoredOver | null>(null);
  const [summaries, setSummaries] = useState<InningsSummaryDto[]>([]);
  const [chatMessages, setChatMessages] = useState<ChatMessageDto[]>([]);
  const [status, setStatus] = useState<ConnectionStatus>('connecting');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [wakingUp, setWakingUp] = useState(false);
  const [wakingElapsedSec, setWakingElapsedSec] = useState(0);
  const [latestLiveSeq, setLatestLiveSeq] = useState<number | null>(null);
  const [latestCommentary, setLatestCommentary] = useState<string>('');
  const [lastUpdatedAt, setLastUpdatedAt] = useState<number | null>(null);
  const [reloadNonce, setReloadNonce] = useState(0);

  const lastSeqRef = useRef<number>(0);
  const matchRef = useRef<MatchDto | null>(null);
  const dataLoadedRef = useRef<boolean>(false);
  const wsEverOpenedRef = useRef<boolean>(false);
  const pendingCommentaryRef = useRef<Map<number, string>>(new Map());
  const wsRef = useRef<WebSocket | null>(null);
  const reconnectTimerRef = useRef<number | null>(null);
  const bootRetryTimerRef = useRef<number | null>(null);
  const wakeTimerRef = useRef<number | null>(null);
  const wakeIntervalRef = useRef<number | null>(null);
  const attemptRef = useRef<number>(0);
  const disposedRef = useRef<boolean>(false);

  const retry = useCallback(() => {
    setError(null);
    setReloadNonce((n) => n + 1);
  }, []);

  const refreshLeaderboard = useCallback(async () => {
    try {
      const res = await api.getLeaderboard(matchId);
      setLeaderboard(res.leaderboard);
    } catch {
      // Keep existing leaderboard on transient error
    }
  }, [matchId]);

  const appendChatMessage = useCallback((msg: ChatMessageDto) => {
    setChatMessages((prev) => {
      if (prev.some((m) => m.id === msg.id)) return prev;
      return [...prev, msg];
    });
  }, []);

  useEffect(() => {
    disposedRef.current = false;
    dataLoadedRef.current = false;
    wsEverOpenedRef.current = false;
    pendingCommentaryRef.current = new Map();
    lastSeqRef.current = 0;
    attemptRef.current = 0;
    const bootStartedAt = Date.now();
    setLoading(true);
    setError(null);
    setWakingUp(false);
    setWakingElapsedSec(0);
    setStatus(navigator.onLine ? 'connecting' : 'offline');

    const stopWakeTimers = () => {
      if (wakeTimerRef.current !== null) {
        window.clearTimeout(wakeTimerRef.current);
        wakeTimerRef.current = null;
      }
      if (wakeIntervalRef.current !== null) {
        window.clearInterval(wakeIntervalRef.current);
        wakeIntervalRef.current = null;
      }
      setWakingUp(false);
    };

    const startWakeWatcher = () => {
      if (!navigator.onLine) return;
      wakeTimerRef.current = window.setTimeout(() => {
        if (disposedRef.current) return;
        if (dataLoadedRef.current && wsEverOpenedRef.current) return;
        setWakingUp(true);
        setWakingElapsedSec(Math.floor((Date.now() - bootStartedAt) / 1000));
        wakeIntervalRef.current = window.setInterval(() => {
          if (disposedRef.current) return;
          setWakingElapsedSec(Math.floor((Date.now() - bootStartedAt) / 1000));
        }, 1000);
      }, WAKE_BANNER_DELAY_MS);
    };

    startWakeWatcher();

    const clearTimer = () => {
      if (reconnectTimerRef.current !== null) {
        window.clearTimeout(reconnectTimerRef.current);
        reconnectTimerRef.current = null;
      }
      if (bootRetryTimerRef.current !== null) {
        window.clearTimeout(bootRetryTimerRef.current);
        bootRetryTimerRef.current = null;
      }
    };

    const closeSocket = () => {
      clearTimer();
      if (wsRef.current) {
        const s = wsRef.current;
        wsRef.current = null;
        s.onopen = null;
        s.onmessage = null;
        s.onerror = null;
        s.onclose = null;
        if (s.readyState === WebSocket.OPEN || s.readyState === WebSocket.CONNECTING) {
          s.close(1000, 'Switching or unmounting');
        }
      }
    };

    const scheduleReconnect = () => {
      if (disposedRef.current) return;
      if (!navigator.onLine) {
        setStatus('offline');
        return;
      }
      setStatus('reconnecting');
      const base = Math.min(15_000, 1000 * Math.pow(2, attemptRef.current));
      attemptRef.current = Math.min(attemptRef.current + 1, 6);
      const jitter = base * (0.75 + Math.random() * 0.5);
      clearTimer();
      reconnectTimerRef.current = window.setTimeout(connectWs, Math.round(jitter));
    };

    const connectWs = () => {
      if (disposedRef.current) return;
      if (!navigator.onLine) {
        setStatus('offline');
        return;
      }
      closeSocket();
      setStatus(attemptRef.current > 0 ? 'reconnecting' : 'connecting');

      const url = `${WS_URL}/ws?matchId=${encodeURIComponent(matchId)}&since=${lastSeqRef.current}`;
      const ws = new WebSocket(url);
      wsRef.current = ws;

      ws.onopen = () => {
        if (disposedRef.current || wsRef.current !== ws) return;
        attemptRef.current = 0;
        wsEverOpenedRef.current = true;
        if (dataLoadedRef.current) {
          stopWakeTimers();
        }
        setStatus('live');
      };

      ws.onmessage = (event) => {
        if (disposedRef.current || wsRef.current !== ws) return;
        let payload: { type?: string };
        try {
          payload = JSON.parse(String(event.data));
        } catch {
          return;
        }

        if (payload.type === 'ball') {
          const ball = payload as BallDto;
          if (!Number.isInteger(ball.seq) || ball.seq <= lastSeqRef.current) {
            return;
          }
          lastSeqRef.current = ball.seq;
          setLatestLiveSeq(ball.seq);
          setBalls((prev) => {
            const merged = mergeSortedBalls(prev, [ball], pendingCommentaryRef.current);
            if (matchRef.current) {
              const savedAt = saveOfflineSnapshot(matchId, matchRef.current, merged);
              setLastUpdatedAt(savedAt);
            }
            return merged;
          });
          setMatch((prev) => {
            if (!prev) return prev;
            const legalCount = ball.scoreboard?.legalBalls ?? prev.scoreboard.legalBalls;
            const updated: MatchDto = {
              ...prev,
              gameNumber: ball.gameNumber,
              currentInnings: ball.innings,
              currentOver: Math.floor(legalCount / 6),
              lastSeq: ball.seq,
              scoreboard: ball.scoreboard ?? prev.scoreboard,
            };
            matchRef.current = updated;
            return updated;
          });
          if (ball.commentary) {
            setLatestCommentary(ball.commentary);
          }
          return;
        }

        if (payload.type === 'commentary') {
          const comm = payload as WsCommentaryMessage;
          setLatestCommentary(comm.text);
          setBalls((prev) => {
            let found = false;
            const next = prev.map((b) => {
              if (b.seq === comm.seq) {
                found = true;
                return { ...b, commentary: comm.text };
              }
              return b;
            });
            if (!found) {
              pendingCommentaryRef.current.set(comm.seq, comm.text);
              return prev;
            }
            return next;
          });
          return;
        }

        if (payload.type === 'chat') {
          const msg = payload as WsChatMessage;
          appendChatMessage({
            id: msg.id,
            userId: msg.userId,
            userName: msg.userName,
            text: msg.text,
            ts: msg.ts,
          });
          return;
        }

        if (payload.type === 'leaderboard') {
          const lb = payload as WsLeaderboardMessage;
          setLeaderboard(lb.leaderboard);
          setLastScoredOver({
            innings: lb.innings,
            over: lb.over,
            actualRuns: lb.actualRuns,
            actualBucket: lb.actualBucket,
          });
          return;
        }

        if (payload.type === 'innings_summary') {
          const sum = payload as WsInningsSummaryMessage;
          setSummaries((prev) => {
            const rest = prev.filter(
              (s) => !(s.gameNumber === sum.gameNumber && s.innings === sum.innings)
            );
            return [
              {
                id: sum.id,
                matchId: sum.matchId,
                gameNumber: sum.gameNumber,
                innings: sum.innings,
                highlights: sum.highlights,
                source: sum.source ?? null,
                createdAt: sum.createdAt,
              },
              ...rest,
            ];
          });
        }
      };

      ws.onerror = () => {
        // onclose always follows and schedules reconnect
      };

      ws.onclose = () => {
        if (disposedRef.current || wsRef.current !== ws) return;
        wsRef.current = null;
        scheduleReconnect();
      };
    };

    const handleOnline = () => {
      if (disposedRef.current) return;
      attemptRef.current = 0;
      connectWs();
    };

    const handleOffline = () => {
      if (disposedRef.current) return;
      closeSocket();
      setStatus('offline');
    };

    window.addEventListener('online', handleOnline);
    window.addEventListener('offline', handleOffline);

    let bootAttempt = 0;
    const loadInitialData = async () => {
      try {
        const matchesRes = await api.getMatches();
        if (disposedRef.current) return;

        const foundMatch = matchesRes.matches.find((m) => m.id === matchId) ?? null;
        if (!foundMatch) {
          throw new Error(`Match "${matchId}" was not found.`);
        }

        // Fetch ONLY the latest 50 balls on first load (never full history).
        const headSeq = foundMatch.lastSeq ?? 0;
        const sinceSeq = Math.max(0, headSeq - INITIAL_BALLS_WINDOW);

        const [ballsRes, lbRes, chatRes, sumRes] = await Promise.all([
          api.getBallsSince(matchId, sinceSeq),
          api.getLeaderboard(matchId),
          api.getChat(matchId, 50),
          api.getSummaries(matchId).catch(() => ({ summaries: [] as InningsSummaryDto[] })),
        ]);
        if (disposedRef.current) return;

        setMatch(foundMatch);
        matchRef.current = foundMatch;
        setLeaderboard(lbRes.leaderboard);
        setChatMessages(chatRes.messages);
        setSummaries(sumRes.summaries);

        const initialBalls = mergeSortedBalls([], ballsRes.balls, pendingCommentaryRef.current);
        setBalls(initialBalls);
        const savedAt = saveOfflineSnapshot(matchId, foundMatch, initialBalls);
        setLastUpdatedAt(savedAt);
        const maxBallSeq = initialBalls.length > 0 ? initialBalls[initialBalls.length - 1].seq : headSeq;
        lastSeqRef.current = maxBallSeq;
        const lastWithComm = [...initialBalls].reverse().find((b) => b.commentary);
        if (lastWithComm?.commentary) {
          setLatestCommentary(lastWithComm.commentary);
        }

        dataLoadedRef.current = true;
        setError(null);
        setLoading(false);
        connectWs();
      } catch (err) {
        if (disposedRef.current) return;
        const elapsedMs = Date.now() - bootStartedAt;

        // Keep retrying with backoff until 150s have passed (Render cold start tolerance).
        if (navigator.onLine && elapsedMs < INITIAL_RETRY_TIMEOUT_MS) {
          const delayMs = Math.min(10_000, Math.round(1500 * Math.pow(1.6, bootAttempt)));
          bootAttempt = Math.min(bootAttempt + 1, 6);
          setStatus('connecting');
          bootRetryTimerRef.current = window.setTimeout(() => {
            void loadInitialData();
          }, delayMs);
          return;
        }

        stopWakeTimers();
        const snapshot = loadOfflineSnapshot(matchId);
        if (snapshot) {
          setMatch(snapshot.match);
          matchRef.current = snapshot.match;
          setBalls(snapshot.balls);
          setLastUpdatedAt(snapshot.savedAt);
          lastSeqRef.current =
            snapshot.balls.length > 0 ? snapshot.balls[snapshot.balls.length - 1].seq : 0;
          setError(null);
        } else {
          setError(err instanceof Error ? err.message : 'Failed to load match data.');
        }
        setLoading(false);
        setStatus('offline');
      }
    };

    void loadInitialData();

    return () => {
      disposedRef.current = true;
      stopWakeTimers();
      window.removeEventListener('online', handleOnline);
      window.removeEventListener('offline', handleOffline);
      closeSocket();
    };
  }, [matchId, reloadNonce, appendChatMessage]);

  const activeGameNumber = match?.gameNumber ?? (balls.length > 0 ? balls[balls.length - 1].gameNumber : 1);
  const currentGameBalls = useMemo(
    () => balls.filter((b) => b.gameNumber === activeGameNumber),
    [balls, activeGameNumber]
  );

  const scoreboard = useMemo(
    () => deriveScoreboard(currentGameBalls, match),
    [currentGameBalls, match]
  );

  return {
    match,
    balls: currentGameBalls,
    allBalls: balls,
    scoreboard,
    leaderboard,
    lastScoredOver,
    summaries,
    chatMessages,
    status,
    loading,
    error,
    wakingUp,
    wakingElapsedSec,
    latestLiveSeq,
    latestCommentary,
    lastUpdatedAt,
    retry,
    refreshLeaderboard,
    appendChatMessage,
  };
}
