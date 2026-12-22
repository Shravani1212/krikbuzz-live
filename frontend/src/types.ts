export type UserRole = 'fan' | 'admin';

export interface UserDto {
  id: string;
  email: string;
  name: string;
  role: UserRole;
}

export interface AuthResponse {
  token: string;
  user: UserDto;
}

export interface Scoreboard {
  runs: number;
  wickets: number;
  legalBalls: number;
  overs: string;
  runRate: number;
  wides: number;
  noBalls: number;
}

export interface MatchDto {
  id: string;
  title: string;
  teamA: string;
  teamB: string;
  oversPerInnings: number;
  status: 'LIVE' | 'COMPLETED' | string;
  gameNumber: number;
  currentInnings: number;
  currentOver: number;
  lastSeq: number;
  scoreboard: Scoreboard;
}

export type ExtraType = 'NONE' | 'WIDE' | 'NO_BALL';

export interface BallDto {
  type: 'ball';
  matchId: string;
  gameNumber: number;
  seq: number;
  innings: number;
  over: number;
  ballInOver: number;
  batter: string;
  bowler: string;
  runsBatter: number;
  extras: number;
  totalRuns: number;
  extraType: ExtraType;
  legal: boolean;
  wicket: boolean;
  wicketType: string | null;
  commentary: string | null;
  scoreboard: Scoreboard | null;
  createdTs: number;
  serverTs: number;
  createdAt: string;
}

export type PredictionBucket = '0-5' | '6-10' | '11+';
export type PredictionOutcome = 'PENDING' | 'EXACT' | 'ADJACENT' | 'MISS';

export interface PredictionDto {
  id: number;
  matchId: string;
  gameNumber: number;
  innings: number;
  over: number;
  bucket: PredictionBucket;
  points: number | null;
  outcome: PredictionOutcome;
  createdAt: string;
}

export interface LeaderboardEntry {
  rank: number;
  userId: string;
  name: string;
  points: number;
  predictions: number;
  correct: number;
}

export interface ChatMessageDto {
  id: number;
  userId: string;
  userName: string;
  text: string;
  ts: number;
}

export interface WsCommentaryMessage {
  type: 'commentary';
  seq: number;
  text: string;
}

export interface WsChatMessage extends ChatMessageDto {
  type: 'chat';
}

export interface WsLeaderboardMessage {
  type: 'leaderboard';
  matchId: string;
  gameNumber: number;
  innings: number;
  over: number;
  actualRuns: number;
  actualBucket: string;
  leaderboard: LeaderboardEntry[];
}

export interface InningsSummaryDto {
  id?: number;
  matchId: string;
  gameNumber: number;
  innings: number;
  highlights: string[];
  source?: string | null;
  createdAt: string;
}

export interface WsInningsSummaryMessage extends InningsSummaryDto {
  type: 'innings_summary';
}

export type ConnectionStatus = 'connecting' | 'live' | 'reconnecting' | 'offline';
export type MatchTab = 'live' | 'predict' | 'leaderboard' | 'chat';
