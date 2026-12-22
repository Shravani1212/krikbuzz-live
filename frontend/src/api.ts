import { API_URL } from './config';
import type {
  AuthResponse,
  BallDto,
  ChatMessageDto,
  InningsSummaryDto,
  LeaderboardEntry,
  MatchDto,
  PredictionBucket,
  PredictionDto,
} from './types';

export class ApiError extends Error {
  status: number;
  code: string;
  retryAfter?: number;

  constructor(status: number, code: string, message: string, retryAfter?: number) {
    super(message);
    this.status = status;
    this.code = code;
    this.retryAfter = retryAfter;
  }
}

async function request<T>(path: string, options: RequestInit = {}, token?: string | null): Promise<T> {
  const headers = new Headers(options.headers);
  if (options.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (token) {
    headers.set('Authorization', `Bearer ${token}`);
  }

  let res: Response;
  try {
    res = await fetch(`${API_URL}${path}`, { ...options, headers });
  } catch {
    throw new ApiError(0, 'NETWORK_ERROR', 'Unable to reach server. Check your connection and retry.');
  }

  if (!res.ok) {
    let error = `Request failed (${res.status})`;
    let code = 'HTTP_ERROR';
    try {
      const body = (await res.json()) as { error?: string; code?: string };
      if (body.error) error = body.error;
      if (body.code) code = body.code;
    } catch {
      // Ignore non-JSON error bodies
    }
    const retryAfterHeader = res.headers.get('Retry-After');
    const retryAfter = retryAfterHeader ? Number.parseInt(retryAfterHeader, 10) : undefined;
    throw new ApiError(res.status, code, error, Number.isFinite(retryAfter) ? retryAfter : undefined);
  }

  return (await res.json()) as T;
}

export const api = {
  signup(email: string, password: string, name: string) {
    return request<AuthResponse>('/api/auth/signup', {
      method: 'POST',
      body: JSON.stringify({ email, password, name }),
    });
  },

  login(email: string, password: string) {
    return request<AuthResponse>('/api/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    });
  },

  getMatches() {
    return request<{ matches: MatchDto[] }>('/api/matches');
  },

  getBallsSince(matchId: string, since = 0) {
    return request<{ balls: BallDto[] }>(
      `/api/matches/${encodeURIComponent(matchId)}/balls?since=${encodeURIComponent(String(since))}`
    );
  },

  getLeaderboard(matchId: string) {
    return request<{ leaderboard: LeaderboardEntry[] }>(
      `/api/matches/${encodeURIComponent(matchId)}/leaderboard`
    );
  },

  getMyPredictions(matchId: string, token: string) {
    return request<{ predictions: PredictionDto[] }>(
      `/api/matches/${encodeURIComponent(matchId)}/predictions/me`,
      {},
      token
    );
  },

  createPrediction(matchId: string, innings: number, over: number, bucket: PredictionBucket, token: string) {
    return request<PredictionDto>(
      `/api/matches/${encodeURIComponent(matchId)}/predictions`,
      {
        method: 'POST',
        body: JSON.stringify({ innings, over, bucket }),
      },
      token
    );
  },

  getChat(matchId: string, limit = 50) {
    return request<{ messages: ChatMessageDto[] }>(
      `/api/matches/${encodeURIComponent(matchId)}/chat?limit=${limit}`
    );
  },

  postChat(matchId: string, text: string, token: string) {
    return request<ChatMessageDto>(
      `/api/matches/${encodeURIComponent(matchId)}/chat`,
      {
        method: 'POST',
        body: JSON.stringify({ text }),
      },
      token
    );
  },

  askMatch(matchId: string, question: string) {
    return request<{ answer: string }>(`/api/matches/${encodeURIComponent(matchId)}/ask`, {
      method: 'POST',
      body: JSON.stringify({ question }),
    });
  },

  getSummaries(matchId: string) {
    return request<{ summaries: InningsSummaryDto[] }>(
      `/api/matches/${encodeURIComponent(matchId)}/summaries`
    );
  },
};
