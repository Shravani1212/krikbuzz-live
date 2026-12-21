import type { CSSProperties } from 'react';

export function CricketBall({ size = 24, className = '' }: { size?: number; className?: string }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 32 32"
      fill="none"
      className={className}
      aria-hidden="true"
    >
      <defs>
        <radialGradient id="kb-ball-grad" cx="35%" cy="30%" r="70%">
          <stop offset="0%" stopColor="#f87171" />
          <stop offset="50%" stopColor="#dc2626" />
          <stop offset="100%" stopColor="#7f1d1d" />
        </radialGradient>
      </defs>
      <circle cx="16" cy="16" r="14" fill="url(#kb-ball-grad)" />
      <path
        d="M8 6.5C13 11.5 13 20.5 8 25.5"
        stroke="#fef3c7"
        strokeWidth="1.6"
        strokeDasharray="2.2 2"
        strokeLinecap="round"
      />
      <path
        d="M24 6.5C19 11.5 19 20.5 24 25.5"
        stroke="#fef3c7"
        strokeWidth="1.6"
        strokeDasharray="2.2 2"
        strokeLinecap="round"
      />
      <ellipse cx="11.5" cy="10" rx="3" ry="1.8" fill="#ffffff" opacity="0.28" transform="rotate(-25 11.5 10)" />
    </svg>
  );
}

export function Stumps({
  size = 48,
  scattered = false,
  className = '',
}: {
  size?: number;
  scattered?: boolean;
  className?: string;
}) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 48 48"
      fill="none"
      className={className}
      aria-hidden="true"
    >
      {/* Left stump */}
      <rect
        x="13"
        y="12"
        width="4"
        height="30"
        rx="2"
        fill="#f5d08a"
        stroke="#92400e"
        strokeWidth="1"
        className={scattered ? 'kb-stump-left' : ''}
        style={{ transformOrigin: '15px 42px' }}
      />
      {/* Middle stump */}
      <rect
        x="22"
        y="12"
        width="4"
        height="30"
        rx="2"
        fill="#f5d08a"
        stroke="#92400e"
        strokeWidth="1"
        className={scattered ? 'kb-stump-mid' : ''}
        style={{ transformOrigin: '24px 42px' }}
      />
      {/* Right stump */}
      <rect
        x="31"
        y="12"
        width="4"
        height="30"
        rx="2"
        fill="#f5d08a"
        stroke="#92400e"
        strokeWidth="1"
        className={scattered ? 'kb-stump-right' : ''}
        style={{ transformOrigin: '33px 42px' }}
      />
      {/* Left bail */}
      <rect
        x="13"
        y="9"
        width="10"
        height="3"
        rx="1.5"
        fill="#fbbf24"
        stroke="#92400e"
        strokeWidth="0.9"
        className={scattered ? 'kb-bail-left' : ''}
        style={{ transformOrigin: '18px 10px' }}
      />
      {/* Right bail */}
      <rect
        x="25"
        y="9"
        width="10"
        height="3"
        rx="1.5"
        fill="#fbbf24"
        stroke="#92400e"
        strokeWidth="0.9"
        className={scattered ? 'kb-bail-right' : ''}
        style={{ transformOrigin: '30px 10px' }}
      />
      {/* Base crease */}
      <rect x="8" y="41" width="32" height="2.2" rx="1" fill="#e2e8f0" opacity="0.65" />
    </svg>
  );
}

export function Bat({ size = 24, className = '' }: { size?: number; className?: string }) {
  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 32 32"
      fill="none"
      className={className}
      aria-hidden="true"
    >
      <g transform="rotate(35 16 16)">
        <rect x="14.2" y="2" width="3.6" height="9" rx="1.6" fill="#4f46e5" />
        <path d="M13 11h6l1 17a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2l1-17Z" fill="#f3d299" stroke="#92400e" strokeWidth="1" />
        <line x1="16" y1="11.5" x2="16" y2="28" stroke="#b45309" strokeWidth="0.9" opacity="0.55" />
      </g>
    </svg>
  );
}

function getInitials(teamName: string): string {
  const words = teamName.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return 'TM';
  if (words.length === 1) return words[0].slice(0, 2).toUpperCase();
  return (words[0][0] + words[1][0]).toUpperCase();
}

export function TeamCrest({
  name,
  variant = 'a',
  size = 40,
}: {
  name: string;
  variant?: 'a' | 'b';
  size?: number;
}) {
  const gradId = `kb-crest-${variant}`;
  const from = variant === 'a' ? '#6d4ac4' : '#0e8fa6';
  const to = variant === 'a' ? '#4f46e5' : '#4d9f2f';
  const initials = getInitials(name);

  return (
    <svg
      width={size}
      height={size}
      viewBox="0 0 44 48"
      fill="none"
      className="shrink-0 drop-shadow-sm"
      role="img"
      aria-label={`${name} crest`}
    >
      <defs>
        <linearGradient id={gradId} x1="0%" y1="0%" x2="100%" y2="100%">
          <stop offset="0%" stopColor={from} />
          <stop offset="100%" stopColor={to} />
        </linearGradient>
      </defs>
      <path
        d="M22 2L40 9V24C40 35.2 31.8 42.4 22 46C12.2 42.4 4 35.2 4 24V9L22 2Z"
        fill={`url(#${gradId})`}
        stroke="#ffffff"
        strokeOpacity="0.6"
        strokeWidth="1.5"
      />
      <path
        d="M22 7L35 12V23.5C35 32 29 37.8 22 41C15 37.8 9 32 9 23.5V12L22 7Z"
        fill="#ffffff"
        fillOpacity="0.12"
      />
      <text
        x="22"
        y="29"
        textAnchor="middle"
        fill="#ffffff"
        fontSize="14"
        fontWeight="800"
        fontFamily="Plus Jakarta Sans, Inter, sans-serif"
      >
        {initials}
      </text>
    </svg>
  );
}

/**
 * Decorative top-down stadium oval with a 22-yard pitch strip and animated delivery dot.
 * Strictly decorative — does NOT encode shot direction or wagon-wheel statistics.
 */
export function PitchGraphic({
  animationKey,
  paused = false,
  outcomeColor = 'var(--accent-red)',
}: {
  animationKey: number | null;
  paused?: boolean;
  outcomeColor?: string;
}) {
  const showDelivery = animationKey !== null && !paused;
  const ballStyle: CSSProperties = {
    backgroundColor: outcomeColor,
  };

  return (
    <div className="kb-card w-full overflow-hidden rounded-card p-3.5" aria-hidden="true">
      <div className="mb-2 flex items-center justify-between gap-2 text-[11px] font-bold uppercase tracking-wider text-muted">
        <span className="truncate">Pitch View</span>
        <span className="shrink-0 text-[10px] font-semibold normal-case tracking-normal opacity-85">
          Decorative
        </span>
      </div>

      <div className="relative h-[140px] w-full overflow-hidden rounded-2xl border border-line lg:h-[150px] lg:max-h-[180px]">
        <svg viewBox="0 0 540 200" className="h-full w-full" preserveAspectRatio="xMidYMid slice">
          <defs>
            <radialGradient id="kb-ground-grad" cx="50%" cy="50%" r="60%">
              <stop offset="0%" stopColor="var(--ground-inner)" />
              <stop offset="100%" stopColor="var(--ground-outer)" />
            </radialGradient>
          </defs>
          {/* Outfield oval */}
          <rect width="540" height="200" fill="var(--ground-outer)" />
          <ellipse cx="270" cy="100" rx="258" ry="90" fill="url(#kb-ground-grad)" />
          {/* Boundary rope */}
          <ellipse
            cx="270"
            cy="100"
            rx="246"
            ry="82"
            fill="none"
            stroke="#ffffff"
            strokeOpacity="0.65"
            strokeWidth="2"
            strokeDasharray="6 5"
          />
          {/* 30-yard circle */}
          <ellipse
            cx="270"
            cy="100"
            rx="145"
            ry="54"
            fill="none"
            stroke="#ffffff"
            strokeOpacity="0.32"
            strokeWidth="1.4"
            strokeDasharray="4 6"
          />
          {/* 22-yard pitch strip */}
          <rect x="176" y="83" width="188" height="34" rx="4" fill="#d9b987" stroke="#b08952" strokeWidth="1" />
          {/* Popping creases */}
          <line x1="196" y1="81" x2="196" y2="119" stroke="#ffffff" strokeWidth="2" />
          <line x1="344" y1="81" x2="344" y2="119" stroke="#ffffff" strokeWidth="2" />
          {/* Bowler end stumps (left) */}
          <g fill="#f5d08a" stroke="#78350f" strokeWidth="0.6">
            <rect x="184" y="92" width="2.4" height="16" rx="1" />
            <rect x="188" y="92" width="2.4" height="16" rx="1" />
            <rect x="192" y="92" width="2.4" height="16" rx="1" />
          </g>
          {/* Batter end stumps (right) */}
          <g fill="#f5d08a" stroke="#78350f" strokeWidth="0.6">
            <rect x="345.6" y="92" width="2.4" height="16" rx="1" />
            <rect x="349.6" y="92" width="2.4" height="16" rx="1" />
            <rect x="353.6" y="92" width="2.4" height="16" rx="1" />
          </g>
          {/* Subtle labels */}
          <text x="164" y="104" textAnchor="end" fill="#ffffff" fillOpacity="0.78" fontSize="10" fontWeight="700" fontFamily="Plus Jakarta Sans, sans-serif">
            BOWL
          </text>
          <text x="376" y="104" textAnchor="start" fill="#ffffff" fillOpacity="0.78" fontSize="10" fontWeight="700" fontFamily="Plus Jakarta Sans, sans-serif">
            BAT
          </text>
        </svg>

        {/* Animated ball travelling from bowler's end to batter's end (GPU transform + opacity only) */}
        {showDelivery && (
          <span
            key={animationKey}
            style={ballStyle}
            className="kb-pitch-delivery pointer-events-none absolute left-[35%] top-1/2 h-3.5 w-3.5 -translate-y-1/2 rounded-full border border-white/80 shadow-md"
          />
        )}
      </div>
    </div>
  );
}
