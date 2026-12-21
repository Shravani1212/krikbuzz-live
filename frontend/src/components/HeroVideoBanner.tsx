import { useEffect, useRef, useState } from 'react';
import type { ConnectionStatus, MatchDto } from '../types';
import { CricketBall } from './CricketAssets';

interface HeroVideoBannerProps {
  match: MatchDto | null;
  status: ConnectionStatus;
}

export function HeroVideoBanner({ match, status }: HeroVideoBannerProps) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [reducedMotion, setReducedMotion] = useState(
    () =>
      typeof window !== 'undefined' &&
      Boolean(window.matchMedia?.('(prefers-reduced-motion: reduce)').matches)
  );
  const [userPaused, setUserPaused] = useState(false);
  const [muted, setMuted] = useState(true);
  const [videoFailed, setVideoFailed] = useState(false);

  useEffect(() => {
    if (!window.matchMedia) return;
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    const onChange = (e: MediaQueryListEvent) => setReducedMotion(e.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  const shouldPlay = !userPaused && !reducedMotion && !videoFailed;

  useEffect(() => {
    const el = videoRef.current;
    if (!el) return;

    const syncPlayback = () => {
      if (document.hidden || !shouldPlay) {
        el.pause();
      } else {
        el.play().catch(() => {
          // Autoplay might be blocked by browser policy; user can press Play.
        });
      }
    };

    syncPlayback();
    document.addEventListener('visibilitychange', syncPlayback);
    return () => document.removeEventListener('visibilitychange', syncPlayback);
  }, [shouldPlay]);

  const handleTogglePlay = () => {
    const el = videoRef.current;
    if (!el) return;
    if (el.paused) {
      setReducedMotion(false);
      setUserPaused(false);
      el.play().catch(() => {});
    } else {
      setUserPaused(true);
      el.pause();
    }
  };

  const handleToggleMute = () => {
    const el = videoRef.current;
    if (!el) return;
    const next = !muted;
    el.muted = next;
    setMuted(next);
  };

  const teamA = match?.teamA ?? 'Team A';
  const teamB = match?.teamB ?? 'Team B';
  const isPlaying = shouldPlay;

  return (
    <section aria-label="Featured match video" className="w-full px-4 pb-1 pt-2 md:px-6 lg:px-8">
      <div className="kb-card relative h-[148px] w-full overflow-hidden rounded-panel bg-[#12102b] sm:h-[180px] lg:h-[210px]">
        {!videoFailed ? (
          <video
            ref={videoRef}
            src="/videos/hero-stadium.mp4"
            poster="/images/stadium-hero.jpg"
            autoPlay={!reducedMotion}
            loop
            muted={muted}
            playsInline
            preload="metadata"
            onError={() => setVideoFailed(true)}
            aria-label="Krikbuzz Live stadium atmosphere video"
            className="h-full w-full select-none object-cover object-center"
          />
        ) : (
          <img
            src="/images/stadium-hero.jpg"
            alt="Krikbuzz Live stadium"
            draggable={false}
            className="h-full w-full select-none object-cover object-center"
          />
        )}

        {/* Cinematic dark gradient scrim for crisp AA+ overlay text */}
        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 bg-gradient-to-t from-[#12102b]/85 via-[#12102b]/25 to-transparent"
        />

        {/* Overlay match title & live badge */}
        <div className="pointer-events-none absolute inset-x-0 bottom-0 flex items-end justify-between gap-3 p-3.5 sm:p-5">
          <div className="min-w-0">
            <div className="mb-1 inline-flex items-center gap-1.5 rounded-full border border-white/25 bg-[#12102b]/55 px-2.5 py-0.5 text-[10px] font-bold uppercase tracking-wider text-white backdrop-blur-sm">
              <span
                className={`h-1.5 w-1.5 rounded-full ${
                  status === 'live' ? 'bg-[#4ade80] animate-pulse' : 'bg-[#fbbf24]'
                }`}
                aria-hidden="true"
              />
              {status === 'live' ? 'Live Match Centre' : 'Match Centre'}
            </div>
            <p className="truncate text-base font-extrabold tracking-tight text-white drop-shadow-sm sm:text-xl lg:text-2xl">
              <span className="inline-flex items-center gap-2">
                <CricketBall size={20} className="hidden sm:inline-block" />
                {teamA} <span className="text-white/75">vs</span> {teamB}
              </span>
            </p>
            <p className="truncate text-[11px] font-medium text-white/85 sm:text-xs">
              Game #{match?.gameNumber ?? 1} · Innings {match?.currentInnings ?? 1} ·{' '}
              {match?.oversPerInnings ?? 20} Overs
            </p>
          </div>

          {!videoFailed && (
            <div className="pointer-events-auto flex shrink-0 items-center gap-1.5">
              <button
                type="button"
                onClick={handleTogglePlay}
                aria-label={isPlaying ? 'Pause background video' : 'Play background video'}
                aria-pressed={!isPlaying}
                className="flex h-8 w-8 items-center justify-center rounded-full border border-white/30 bg-[#12102b]/65 text-white backdrop-blur-sm transition hover:bg-[#12102b]/85 sm:h-9 sm:w-9"
              >
                {isPlaying ? (
                  <svg className="h-3.5 w-3.5" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                    <rect x="6" y="4" width="4" height="16" rx="1" />
                    <rect x="14" y="4" width="4" height="16" rx="1" />
                  </svg>
                ) : (
                  <svg className="h-3.5 w-3.5 translate-x-[1px]" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                    <polygon points="5 3 19 12 5 21 5 3" />
                  </svg>
                )}
              </button>
              <button
                type="button"
                onClick={handleToggleMute}
                aria-label={muted ? 'Unmute video' : 'Mute video'}
                aria-pressed={!muted}
                className="flex h-8 w-8 items-center justify-center rounded-full border border-white/30 bg-[#12102b]/65 text-white backdrop-blur-sm transition hover:bg-[#12102b]/85 sm:h-9 sm:w-9"
              >
                {muted ? (
                  <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                    <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
                    <line x1="23" y1="9" x2="17" y2="15" />
                    <line x1="17" y1="9" x2="23" y2="15" />
                  </svg>
                ) : (
                  <svg className="h-4 w-4" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
                    <polygon points="11 5 6 9 2 9 2 15 6 15 11 19 11 5" />
                    <path d="M15.54 8.46a5 5 0 0 1 0 7.07" />
                    <path d="M19.07 4.93a10 10 0 0 1 0 14.14" />
                  </svg>
                )}
              </button>
            </div>
          )}
        </div>
      </div>
    </section>
  );
}
