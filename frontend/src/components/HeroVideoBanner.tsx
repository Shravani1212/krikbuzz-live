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
  const [videoFailed, setVideoFailed] = useState(false);

  useEffect(() => {
    if (!window.matchMedia) return;
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    const onChange = (e: MediaQueryListEvent) => setReducedMotion(e.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  useEffect(() => {
    const el = videoRef.current;
    if (!el) return;

    const syncPlayback = () => {
      if (document.hidden || reducedMotion || videoFailed) {
        el.pause();
      } else {
        el.play().catch(() => {
          // Ignore autoplay restriction errors.
        });
      }
    };

    syncPlayback();
    document.addEventListener('visibilitychange', syncPlayback);
    return () => document.removeEventListener('visibilitychange', syncPlayback);
  }, [reducedMotion, videoFailed]);

  const teamA = match?.teamA ?? 'Team A';
  const teamB = match?.teamB ?? 'Team B';

  return (
    <section aria-label="Featured match video" className="w-full px-4 pb-1 pt-2 md:px-6 lg:px-8">
      <div className="kb-card relative h-[148px] w-full overflow-hidden rounded-panel bg-[#060e1f] sm:h-[180px] lg:h-[210px]">
        {!videoFailed ? (
          <video
            ref={videoRef}
            src="/videos/hero-stadium.mp4"
            poster="/images/stadium-hero.jpg"
            autoPlay={!reducedMotion}
            loop
            muted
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
          className="pointer-events-none absolute inset-0 bg-gradient-to-t from-[#050c1a]/88 via-[#061830]/28 to-transparent"
        />

        {/* Overlay match title & live badge */}
        <div className="pointer-events-none absolute inset-x-0 bottom-0 p-3.5 sm:p-5">
          <div className="min-w-0">
            <div className="mb-1 inline-flex items-center gap-1.5 rounded-full border border-white/25 bg-[#061830]/60 px-2.5 py-0.5 text-[10px] font-bold uppercase tracking-wider text-white backdrop-blur-sm">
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
        </div>
      </div>
    </section>
  );
}
