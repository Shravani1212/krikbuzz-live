import { useEffect, useRef, useState } from 'react';
import { playMomentSound } from '../utils/momentSounds';

export type MomentKind = 'FOUR' | 'SIX' | 'WICKET';

const MOMENT_META: Record<
  MomentKind,
  {
    image: string;
    eyebrow: string;
    bg: string;
    text: string;
    border: string;
    animClass: string;
    shadow: string;
  }
> = {
  FOUR: {
    image: '/images/moment-four.svg',
    eyebrow: 'Boundary',
    bg: 'linear-gradient(125deg, #d95d04 0%, #ff7a1a 60%, #ff9d42 100%)',
    text: '#0a0f1f',
    border: '#ffd7b0',
    animClass: 'kb-wipe-four',
    shadow: '0 18px 42px -10px rgba(255, 122, 26, 0.75)',
  },
  SIX: {
    image: '/images/moment-six.svg',
    eyebrow: 'Maximum',
    bg: 'linear-gradient(125deg, #9d1164 0%, #e11d8f 55%, #ff47b3 100%)',
    text: '#ffffff',
    border: '#ffc2e5',
    animClass: 'kb-wipe-four',
    shadow: '0 18px 44px -10px rgba(225, 29, 143, 0.8)',
  },
  WICKET: {
    image: '/images/moment-wicket.svg',
    eyebrow: 'Out',
    bg: 'linear-gradient(125deg, #a31018 0%, #ff3b3b 65%, #e11d48 100%)',
    text: '#ffffff',
    border: '#ffc9c9',
    animClass: 'kb-wipe-wicket',
    shadow: '0 18px 44px -10px rgba(255, 59, 59, 0.8)',
  },
};

export interface MomentEvent {
  seq: number;
  kind: MomentKind;
  subtitle: string;
}

// Strictly under 1.2s
const DURATION_MS = 1100;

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
    if (hidden) return;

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

    if (active) {
      pendingRef.current = event;
    } else {
      play(event);
    }
  }, [event, hidden, active]);

  useEffect(() => {
    return () => {
      if (timerRef.current !== null) window.clearTimeout(timerRef.current);
    };
  }, []);

  if (!active || hidden) return null;

  const meta = MOMENT_META[active.kind];

  return (
    <div
      className="pointer-events-none fixed inset-x-0 bottom-20 z-30 flex justify-center px-4 sm:bottom-6"
      role="status"
      aria-live="polite"
    >
      <div
        key={active.seq}
        style={{
          background: meta.bg,
          color: meta.text,
          borderColor: meta.border,
          boxShadow: meta.shadow,
        }}
        className={`relative flex items-center gap-3.5 rounded-xl border-2 px-5 py-2 sm:gap-4 sm:px-7 sm:py-2.5 ${
          reducedMotion ? '' : meta.animClass
        }`}
      >
        <img
          src={meta.image}
          alt=""
          width={56}
          height={56}
          draggable={false}
          aria-hidden="true"
          className="h-12 w-12 shrink-0 select-none object-contain drop-shadow-md sm:h-14 sm:w-14"
        />
        <div className="min-w-0 text-left">
          <p className="text-[10px] font-extrabold uppercase tracking-[0.2em] opacity-90">
            {meta.eyebrow}
          </p>
          <p className="kb-display text-4xl leading-[0.88] tracking-wide sm:text-5xl">
            {active.kind}!
          </p>
          <p className="max-w-[220px] truncate text-xs font-bold opacity-95 sm:max-w-[280px]">
            {active.subtitle}
          </p>
        </div>
      </div>
    </div>
  );
}
