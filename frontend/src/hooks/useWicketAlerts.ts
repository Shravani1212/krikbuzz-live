import { useCallback, useEffect, useRef, useState } from 'react';
import type { BallDto } from '../types';
import {
  buildWicketNotificationPayload,
  dispatchWicketNotification,
  isNotificationSupported,
  loadWicketAlertsEnabled,
  saveWicketAlertsEnabled,
} from '../utils/wicketAlerts';

interface UseWicketAlertsParams {
  balls: BallDto[];
  latestLiveSeq: number | null;
  battingTeam: string;
  runs: number;
  wickets: number;
  overs: string;
}

export function useWicketAlerts({
  balls,
  latestLiveSeq,
  battingTeam,
  runs,
  wickets,
  overs,
}: UseWicketAlertsParams) {
  const supported = isNotificationSupported();
  const [enabled, setEnabled] = useState<boolean>(() =>
    supported && Notification.permission === 'granted' && loadWicketAlertsEnabled()
  );
  const [notice, setNotice] = useState<string | null>(null);
  const lastNotifiedSeqRef = useRef<number | null>(null);

  const toggle = useCallback(async () => {
    setNotice(null);
    if (!supported) {
      setNotice('Wicket notifications are not supported in this browser.');
      return;
    }

    if (enabled) {
      setEnabled(false);
      saveWicketAlertsEnabled(false);
      return;
    }

    let permission = Notification.permission;
    if (permission === 'default') {
      try {
        permission = await Notification.requestPermission();
      } catch {
        setNotice('Could not request notification permission.');
        return;
      }
    }

    if (permission === 'granted') {
      setEnabled(true);
      saveWicketAlertsEnabled(true);
      setNotice('Wicket alerts enabled — you will be notified on live wickets.');
    } else {
      setEnabled(false);
      saveWicketAlertsEnabled(false);
      setNotice('Notifications are blocked in your browser settings.');
    }
  }, [enabled, supported]);

  // Fire strictly for NEW live wickets (latestLiveSeq is never set for replayed history).
  useEffect(() => {
    if (!enabled || latestLiveSeq === null) return;
    if (lastNotifiedSeqRef.current === latestLiveSeq) return;

    const ball = balls.find((b) => b.seq === latestLiveSeq);
    if (!ball || !ball.wicket) return;

    lastNotifiedSeqRef.current = latestLiveSeq;
    const payload = buildWicketNotificationPayload(ball, battingTeam, runs, wickets, overs);
    void dispatchWicketNotification(payload.title, payload.body, payload.tag);
  }, [enabled, latestLiveSeq, balls, battingTeam, runs, wickets, overs]);

  // Auto-clear brief informational notice after 5s
  useEffect(() => {
    if (!notice) return;
    const id = window.setTimeout(() => setNotice(null), 5000);
    return () => window.clearTimeout(id);
  }, [notice]);

  return {
    supported,
    enabled,
    notice,
    dismissNotice: () => setNotice(null),
    toggle,
  };
}
