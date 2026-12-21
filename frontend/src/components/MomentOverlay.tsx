import { useEffect, useMemo, useRef, useState, type CSSProperties } from 'react';

export type MomentKind = 'FOUR' | 'SIX' | 'WICKET';

const MOMENT_IMAGE: Record<MomentKind, string> = {
  FOUR: '/images/moment-four.svg',
  SIX: '/images/moment-six.svg',
  WICKET: '/images/moment-wicket.svg',
};

export interface MomentEvent {
  seq: number;
  kind: MomentKind;
  subtitle: string;
}

const DURATION_MS = 1200;

function generateParticles(count: number, seed: number) {
  const capped = Math.min(40, count);
  return Array.from({ length: capped }).map((_, i) => {
    const angle = ((i * 360) / capped + ((seed * 17) % 19)) * (Math.PI / 180);
    const radius = 58 + ((i * 29 + seed * 13) % 66);
    const dx = Math.round(Math.cos(angle) * radius);
    const dy = Math.round(Math.sin(angle) * radius);
    const size = 5 + ((i * 7) % 6);
    return { id: i, dx, dy, size };
  });
}

function usePrefersReducedMotion(): boolean {
  const [reduced, setReduced] = useState(
    () =>
      typeof window !== 'undefined' &&
      Boolean(window.matchMedia?.('(prefers-reduced-motion: reduce)').matches)
  );

  useEffect(() => {
    if (!window.matchMedia) return;
    const mq = window.matchMedia('(prefers-reduced-motion: reduce)');
    const onChange = (e: MediaQueryListEvent) => setReduced(e.matches);
    mq.addEventListener('change', onChange);
    return () => mq.removeEventListener('change', onChange);
  }, []);

  return reduced;
}

export function MomentOverlay({ event }: { event: MomentEvent | null }) {
  const [active, setActive] = useState<MomentEvent | null>(null);
  const [hidden, setHidden] = useState(() =>
    typeof document !== 'undefined' ? document.hidden : false
  );
  const reducedMotion = usePrefersReducedMotion();
  const timerRef = useRef<number | null>(null);
  const pendingRef = useRef<MomentEvent | null>(null);
  const lastSeqRef = useRef<number | null>(null);

  useEffect(() => {
    const onVis = () => setHidden(document.hidden);
    document.addEventListener('visibilitychange', onVis);
    return () => document.removeEventListener('visibilitychange', onVis);
  }, []);

  useEffect(() => {
    if (!event || event.seq === lastSeqRef.current) return;
    lastSeqRef.current = event.seq;

    if (hidden) {
      return;
    }

    const play = (next: MomentEvent) => {
      setActive(next);
      if (timerRef.current !== null) {
        window.clearTimeout(timerRef.current);
      }
      timerRef.current = window.setTimeout(() => {
        timerRef.current = null;
        if (pendingRef.current) {
          const queued = pendingRef.current;
          pendingRef.current = null;
          play(queued);
        } else {
          setActive(null);
        }
      }, DURATION_MS);
    };

    // Maximum one moment animation at a time; skip older queued ones if balls arrive quickly.
    if (active) {
      pendingRef.current = event;
    } else {
      play(event);
    }
  }, [event, hidden, active]);

  useEffect(() => {
    return () => {
      if (timerRef.current !== null) {
        window.clearTimeout(timerRef.current);
      }
    };
  }, []);

  const particles = useMemo(() => {
    if (!active || active.kind === 'WICKET' || reducedMotion) return [];
    return generateParticles(active.kind === 'SIX' ? 36 : 20, active.seq);
  }, [active, reducedMotion]);

  if (!active || hidden) return null;

  const isSix = active.kind === 'SIX';
  const isWicket = active.kind === 'WICKET';

  const bannerBg = isWicket
    ? 'linear-gradient(135deg, #b91c1c 0%, #dc2626 100%)'
    : isSix
      ? 'linear-gradient(135deg, #377620 0%, #4d9f2f 100%)'
      : 'linear-gradient(135deg, #0b7285 0%, #0e8fa6 100%)';

  const particleColor = isSix ? '#4d9f2f' : '#0e8fa6';

  return (
    <div
      className="pointer-events-none fixed inset-x-0 bottom-20 z-30 flex justify-center px-4 sm:bottom-6"
      role="status"
      aria-live="polite"
    >
      <div className="relative flex max-w-full items-center justify-center">
        {/* Burst particles (strictly <= 40, transform + opacity only) */}
        {!reducedMotion &&
          particles.map((p) => {
            const style = {
              '--dx': `${p.dx}px`,
              '--dy': `${p.dy}px`,
              width: `${p.size}px`,
              height: `${p.size}px`,
              backgroundColor: particleColor,
            } as CSSProperties;
            return (
              <span
                key={p.id}
                style={style}
                className="kb-burst-particle absolute rounded-full opacity-0"
                aria-hidden="true"
              />
            );
          })}

        <div
          key={active.seq}
          style={{ background: bannerBg }}
          className={`relative flex items-center gap-3 rounded-2xl border border-white/40 px-4 py-2 text-white shadow-2xl sm:gap-4 sm:px-5 sm:py-2.5 ${
            reducedMotion ? '' : 'kb-moment-banner'
          }`}
        >
          <img
            src={MOMENT_IMAGE[active.kind]}
            alt=""
            width={56}
            height={56}
            draggable={false}
            aria-hidden="true"
            className={`h-12 w-12 shrink-0 select-none object-contain drop-shadow-md sm:h-14 sm:w-14 ${
              reducedMotion ? '' : 'kb-chip-pop'
            }`}
          />
          <div className="min-w-0 text-left">
            <p className="text-xl font-black leading-tight tracking-wider sm:text-2xl">
              {active.kind}!
            </p>
            <p className="truncate text-xs font-semibold text-white/95">{active.subtitle}</p>
          </div>
        </div>
      </div>
    </div>
  );
}
