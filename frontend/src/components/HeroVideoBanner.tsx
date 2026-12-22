import { useEffect, useRef, useState } from 'react';
import type { ConnectionStatus, MatchDto } from '../types';

interface HeroVideoBannerProps {
  match: MatchDto | null;
  status: ConnectionStatus;
}

/**
 * Slim night-match floodlight strip (max 112px tall) with zero blocking background image.
 * Video loads lazily with CSS floodlight gradient underneath so first paint is instant.
 */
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
        el.play().catch(() => {});
      }
    };

    syncPlayback();
    document.addEventListener('visibilitychange', syncPlayback);
    return () => document.removeEventListener('visibilitychange', syncPlayback);
  }, [reducedMotion, videoFailed]);

  const teamA = match?.teamA ?? 'Royal Hawks';
  const teamB = match?.teamB ?? 'Storm Riders';

  return (
    <section aria-label="Match broadcast strip" className="w-full px-4 pt-2 md:px-6 lg:px-8">
      <div
        className="relative h-[78px] w-full overflow-hidden rounded-panel border border-line sm:h-[98px] lg:h-[112px]"
        style={{
          background:
            'radial-gradient(ellipse 50% 90% at 15% 0%, rgba(30,107,255,0.45), transparent 65%), radial-gradient(ellipse 45% 90% at 85% 0%, rgba(184,243,43,0.28), transparent 65%), linear-gradient(110deg, #070d1d 0%, #0f1b38 55%, #070d1d 100%)',
        }}
      >
        {!videoFailed && (
          <video
            ref={videoRef}
            src="/videos/hero-stadium.mp4"
            autoPlay={!reducedMotion}
            loop
            muted
            playsInline
            preload="metadata"
            onError={() => setVideoFailed(true)}
            aria-label="Krikbuzz Live stadium atmosphere"
            className="h-full w-full select-none object-cover object-center opacity-55"
          />
        )}

        <div
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 bg-gradient-to-r from-[#0a0f1f]/90 via-[#0a0f1f]/45 to-[#0a0f1f]/85"
        />

        <div className="pointer-events-none absolute inset-0 flex items-center justify-between gap-3 px-4 sm:px-6">
          <p className="kb-display truncate text-lg text-[#f4f7ff] sm:text-2xl lg:text-3xl">
            <span className="text-[#6ea2ff]">{teamA}</span>
            <span className="mx-2 text-[#8fa0c9]">VS</span>
            <span className="text-[#ffc21a]">{teamB}</span>
          </p>
          <span className="kb-display shrink-0 rounded-md bg-[#b8f32b] px-2.5 py-0.5 text-xs text-[#0a0f1f] sm:text-sm">
            {status === 'live' ? 'ON AIR' : 'MATCH CENTRE'}
          </span>
        </div>
      </div>
    </section>
  );
}
