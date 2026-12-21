import { useEffect, useMemo, useRef, useState, type CSSProperties } from 'react';
import { playMomentSound } from '../utils/momentSounds';

export type MomentKind = 'FOUR' | 'SIX' | 'WICKET';

const MOMENT_META: Record<
  MomentKind,
  {
    image: string;
    eyebrow: string;
    bg: string;
    border: string;
    glow: string;
    particle: string;
    halo: string;
  }
> = {
  FOUR: {
    image: '/images/moment-four.svg',
    eyebrow: 'Boundary!',
    bg: 'linear-gradient(135deg, #0b7285 0%, #0e8fa6 55%, #06b6d4 100%)',
    border: 'rgba(165, 243, 252, 0.9)',
    glow: '0 18px 46px -8px rgba(14, 143, 166, 0.72), 0 0 0 4px rgba(165, 243, 252, 0.28)',
    particle: '#67e8f9',
    halo: 'rgba(6, 182, 212, 0.5)',
  },
  SIX: {
    image: '/images/moment-six.svg',
    eyebrow: 'Maximum!',
    bg: 'linear-gradient(135deg, #2b5f18 0%, #4d9f2f 55%, #65a30d 100%)',
    border: 'rgba(254, 240, 138, 0.95)',
    glow: '0 20px 52px -8px rgba(77, 159, 47, 0.78), 0 0 0 4px rgba(254, 240, 138, 0.34)',
    particle: '#fde047',
    halo: 'rgba(77, 159, 47, 0.55)',
  },
  WICKET: {
    image: '/images/moment-wicket.svg',
    eyebrow: 'Out!',
    bg: 'linear-gradient(135deg, #991b1b 0%, #dc2626 55%, #e11d48 100%)',
    border: 'rgba(254, 202, 202, 0.95)',
    glow: '0 20px 50px -8px rgba(220, 38, 38, 0.78), 0 0 0 4px rgba(254, 202, 202, 0.32)',
    particle: '#fca5a5',
    halo: 'rgba(220, 38, 38, 0.55)',
  },
};

export interface MomentEvent {
  seq: number;
  kind: MomentKind;
  subtitle: string;
}

const DURATION_MS = 1450;

function generateParticles(count: number, seed: number) {
  const capped = Math.min(40, count);
  return Array.from({ length: capped }).map((_, i) => {
    const angle = ((i * 360) / capped + ((seed * 17) % 19)) * (Math.PI / 180);
    const radius = 68 + ((i * 31 + seed * 13) % 78);
    const dx = Math.round(Math.cos(angle) * radius);
    const dy = Math.round(Math.sin(angle) * radius);
    const size = 6 + ((i * 7) % 7);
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

export function MomentOverlay({
  event,
  soundEnabled = true,
}: {
  event: MomentEvent | null;
  soundEnabled?: boolean;
}) {
  const [active, setActive] = useState<MomentEvent | null>(null);
  const [hidden, setHidden] = useState(() =>
    typeof document !== 'undefined' ? document.hidden : false
  );
  const reducedMotion = usePrefersReducedMotion();
  const timerRef = useRef<number | null>(null);
  const pendingRef = useRef<MomentEvent | null>(null);
  const lastSeqRef = useRef<number | null>(null);
  const soundEnabledRef = useRef(soundEnabled);

  useEffect(() => {
    soundEnabledRef.current = soundEnabled;
  }, [soundEnabled]);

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
      playMomentSound(next.kind, soundEnabledRef.current);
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
    if (!active || reducedMotion) return [];
    const count = active.kind === 'SIX' ? 38 : active.kind === 'WICKET' ? 28 : 24;
    return generateParticles(count, active.seq);
  }, [active, reducedMotion]);

  if (!active || hidden) return null;

  const meta = MOMENT_META[active.kind];

  return (
    <div
      className="pointer-events-none fixed inset-x-0 bottom-20 z-30 flex justify-center px-4 sm:bottom-6"
      role="status"
      aria-live="polite"
    >
      <div className="relative flex max-w-full items-center justify-center">
        {/* Highlight glow halo (transform + opacity only) */}
        {!reducedMotion && (
          <span
            aria-hidden="true"
            style={{ backgroundColor: meta.halo }}
            className="kb-moment-halo absolute -inset-3 rounded-3xl blur-xl"
          />
        )}

        {/* Burst particles (strictly <= 40, transform + opacity only) */}
        {!reducedMotion &&
          particles.map((p) => {
            const style = {
              '--dx': `${p.dx}px`,
              '--dy': `${p.dy}px`,
              width: `${p.size}px`,
              height: `${p.size}px`,
              backgroundColor: meta.particle,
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
          style={{
            background: meta.bg,
            borderColor: meta.border,
            boxShadow: meta.glow,
          }}
          className={`relative flex items-center gap-3.5 rounded-3xl border-2 px-5 py-2.5 text-white sm:gap-4 sm:px-6 sm:py-3 ${
            reducedMotion ? '' : 'kb-moment-banner'
          }`}
        >
          <img
            src={meta.image}
            alt=""
            width={64}
            height={64}
            draggable={false}
            aria-hidden="true"
            className={`h-14 w-14 shrink-0 select-none object-contain drop-shadow-lg sm:h-16 sm:w-16 ${
              reducedMotion ? '' : 'kb-chip-pop'
            }`}
          />
          <div className="min-w-0 text-left">
            <span className="inline-block rounded-full bg-white/20 px-2 py-0.5 text-[10px] font-extrabold uppercase tracking-widest text-white">
              {meta.eyebrow}
            </span>
            <p className="text-2xl font-black leading-tight tracking-wider drop-shadow-sm sm:text-3xl">
              {active.kind}!
            </p>
            <p className="max-w-[220px] truncate text-xs font-semibold text-white/95 sm:max-w-[280px]">
              {active.subtitle}
            </p>
          </div>
        </div>
      </div>
    </div>
  );
}
