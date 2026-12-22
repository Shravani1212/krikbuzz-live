import type { BallDto } from '../types';

const STORAGE_KEY = 'krikbuzz_wicket_alerts_v1';

export function isNotificationSupported(): boolean {
  return typeof window !== 'undefined' && 'Notification' in window;
}

export function loadWicketAlertsEnabled(): boolean {
  try {
    return window.localStorage.getItem(STORAGE_KEY) === '1';
  } catch {
    return false;
  }
}

export function saveWicketAlertsEnabled(enabled: boolean): void {
  try {
    window.localStorage.setItem(STORAGE_KEY, enabled ? '1' : '0');
  } catch {
    // Ignore storage errors (private mode / quota)
  }
}

export function buildWicketNotificationPayload(
  ball: BallDto,
  battingTeam: string,
  scoreRuns: number,
  scoreWickets: number,
  overs: string
): { title: string; body: string; tag: string } {
  return {
    title: `WICKET! ${battingTeam} ${scoreRuns}/${scoreWickets} (${overs} ov)`,
    body: `${ball.batter} out (${ball.wicketType ?? 'out'}) b ${ball.bowler}`,
    tag: `wicket-${ball.matchId}-${ball.seq}`,
  };
}

export async function dispatchWicketNotification(
  title: string,
  body: string,
  tag: string
): Promise<boolean> {
  if (!isNotificationSupported() || Notification.permission !== 'granted') {
    return false;
  }
  const options: NotificationOptions = {
    body,
    icon: '/icons/icon.svg',
    badge: '/icons/icon.svg',
    tag,
  };
  try {
    if ('serviceWorker' in navigator) {
      const reg = await navigator.serviceWorker.getRegistration();
      if (reg && typeof reg.showNotification === 'function') {
        await reg.showNotification(title, options);
        return true;
      }
    }
  } catch {
    // Fall back to window Notification constructor
  }
  try {
    new Notification(title, options);
    return true;
  } catch {
    return false;
  }
}
