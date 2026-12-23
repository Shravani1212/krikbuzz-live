import { useEffect, useRef, useState } from 'react';

/**
 * Subtle translucent stadium video pinned behind the glassmorphism UI.
 * Defers video load until after initial paint so mobile LCP stays fast,
 * pauses when tab is hidden, skips loading under prefers-reduced-motion,
 * and uses theme-specific scrims so text contrast stays crisp in both themes.
 */
export function AmbientStadiumVideo() {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [reducedMotion, setReducedMotion] = useState(
    () =>
      typeof window !== 'undefined' &&
      Boolean(window.matchMedia?.('(prefers-reduced-motion: reduce)').matches)
  );
  const [shouldLoad, setShouldLoad] = useState(false);
  const [videoFailed, setVideoFailed] = useState(false);

  useEffect(() => {
    if (!window.matchMedia) return;
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    const onChange = (e: MediaQueryListEvent) => setReducedMotion(e.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  useEffect(() => {
    if (reducedMotion || videoFailed) return;
    const timer = window.setTimeout(() => setShouldLoad(true), 1200);
    return () => window.clearTimeout(timer);
  }, [reducedMotion, videoFailed]);

  useEffect(() => {
    const el = videoRef.current;
    if (!el || !shouldLoad) return;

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
  }, [reducedMotion, videoFailed, shouldLoad]);

  return (
    <div aria-hidden="true" className="pointer-events-none fixed inset-0 z-0 overflow-hidden">
      {shouldLoad && !videoFailed && !reducedMotion && (
        <video
          ref={videoRef}
          src="/videos/hero-stadium.mp4"
          autoPlay
          loop
          muted
          playsInline
          preload="none"
          onError={() => setVideoFailed(true)}
          className="kb-ambient-video h-full w-full select-none object-cover object-center"
        />
      )}
      <div className="kb-ambient-scrim absolute inset-0" />
    </div>
  );
}
