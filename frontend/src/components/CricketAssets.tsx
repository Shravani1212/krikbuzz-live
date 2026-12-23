import type { CSSProperties } from 'react';

export function CricketBall({ size = 24, className = '' }: { size?: number; className?: string }) {
  return (
    <img
      src="/images/cricket-ball.svg"
      alt=""
      width={size}
      height={size}
      draggable={false}
      aria-hidden="true"
      className={`inline-block shrink-0 select-none object-contain ${className}`}
    />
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
  if (!scattered) {
    return (
      <img
        src="/images/stumps.svg"
        alt=""
        width={size}
        height={size}
        draggable={false}
        aria-hidden="true"
        className={`inline-block shrink-0 select-none object-contain ${className}`}
      />
    );
  }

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
    <img
      src="/images/bat.svg"
      alt=""
      width={size}
      height={size}
      draggable={false}
      aria-hidden="true"
      className={`inline-block shrink-0 rotate-[24deg] select-none object-contain ${className}`}
    />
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
  const from = variant === 'a' ? '#1e6bff' : '#ffc21a';
  const to = variant === 'a' ? '#0d47c4' : '#e09b00';
  const textColor = variant === 'a' ? '#ffffff' : '#0a0f1f';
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
        fill={textColor}
        fontSize="14"
        fontWeight="800"
        fontFamily="Barlow Condensed, Barlow, sans-serif"
      >
        {initials}
      </text>
    </svg>
  );
}

/**
 * Decorative isometric stadium oval with animated delivery dot along the pitch strip.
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
      <div className="mb-2 flex items-center justify-between gap-2">
        <span className="kb-heading-slash kb-display truncate text-sm text-fg">Pitch View</span>
        <span className="shrink-0 text-[10px] font-semibold uppercase tracking-wider text-muted">
          Decorative
        </span>
      </div>

      <div className="relative h-[160px] w-full overflow-hidden rounded-2xl border border-line bg-white shadow-soft lg:h-[175px] lg:max-h-[180px] dark:bg-[#e8f1fb]">
        <img
          src="/images/stadium-oval.jpg"
          alt=""
          loading="lazy"
          decoding="async"
          draggable={false}
          className="h-full w-full scale-[1.08] select-none object-cover object-center transition duration-300 dark:brightness-95"
        />

        {/* Animated ball travelling along the isometric pitch strip (GPU transform + opacity only) */}
        {showDelivery && (
          <span
            key={animationKey}
            style={ballStyle}
            className="kb-iso-delivery pointer-events-none absolute left-[43%] top-[55%] h-3 w-3 rounded-full border border-white/90 shadow-md"
          />
        )}
      </div>
    </div>
  );
}
