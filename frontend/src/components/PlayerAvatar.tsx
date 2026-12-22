const ROSTER_JERSEYS: Record<string, number> = {
  // Royal Hawks (Team A)
  'Aarav Mehta': 7,
  'Kabir Nair': 18,
  'Rohan Deshmukh': 45,
  'Vivaan Rao': 12,
  'Devansh Kulkarni': 9,
  'Ishaan Verma': 33,
  'Siddharth Iyer': 24,
  'Nikhil Kapoor': 11,
  'Arjun Malhotra': 27,
  'Karan Sethi': 54,
  'Pranav Joshi': 88,
  // Storm Riders (Team B)
  'Liam Carter': 14,
  'Ethan Brooks': 31,
  'Noah Bennett': 8,
  'Owen Mercer': 22,
  'Lucas Hayes': 19,
  'Mason Reid': 5,
  'Caleb Foster': 41,
  'Dylan Cole': 77,
  'Nathan Price': 16,
  'Grant Shaw': 63,
  'Blake Turner': 90,
};

function getInitials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) return 'PL';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
}

function getJerseyNumber(name: string, explicit?: number): number {
  if (typeof explicit === 'number' && explicit >= 0) return explicit % 100;
  if (ROSTER_JERSEYS[name] !== undefined) return ROSTER_JERSEYS[name];
  let hash = 0;
  for (let i = 0; i < name.length; i++) {
    hash = (hash * 31 + name.charCodeAt(i)) % 99;
  }
  return hash + 1;
}

function isDarkHex(hex: string): boolean {
  const clean = hex.replace('#', '');
  if (clean.length !== 6) return true;
  const r = Number.parseInt(clean.slice(0, 2), 16) / 255;
  const g = Number.parseInt(clean.slice(2, 4), 16) / 255;
  const b = Number.parseInt(clean.slice(4, 6), 16) / 255;
  const lum = 0.2126 * r + 0.7152 * g + 0.0722 * b;
  return lum < 0.52;
}

export interface PlayerAvatarProps {
  name: string;
  team?: 'a' | 'b';
  color?: string;
  jerseyNumber?: number;
  role?: 'bat' | 'ball' | 'none';
  striker?: boolean;
  size?: number;
  className?: string;
}

/**
 * Pure inline SVG player avatar (no image files):
 * - Helmeted bust in team colour
 * - Jersey number & initials
 * - Optional bat or ball role badge
 * - Pulsing lime ring on the striker (GPU transform + opacity, < 1s)
 */
export function PlayerAvatar({
  name,
  team = 'a',
  color,
  jerseyNumber,
  role = 'none',
  striker = false,
  size = 36,
  className = '',
}: PlayerAvatarProps) {
  const bg = color ?? (team === 'b' ? '#ffc21a' : '#1e6bff');
  const fg = isDarkHex(bg) ? '#f4f7ff' : '#0a0f1f';
  const helmetShade = isDarkHex(bg) ? 'rgba(0,0,0,0.28)' : 'rgba(10,15,31,0.18)';
  const initials = getInitials(name);
  const jersey = getJerseyNumber(name, jerseyNumber);

  return (
    <span
      className={`relative inline-flex shrink-0 items-center justify-center ${className}`}
      style={{ width: size, height: size }}
      aria-label={`${name}${role === 'bat' ? ', batter' : role === 'ball' ? ', bowler' : ''}${striker ? ', on strike' : ''}`}
      role="img"
    >
      {striker && (
        <span
          aria-hidden="true"
          className="kb-striker-ring pointer-events-none absolute -inset-[3px] rounded-full border-2 border-[#b8f32b]"
        />
      )}

      <svg
        width={size}
        height={size}
        viewBox="0 0 48 48"
        fill="none"
        className={`rounded-full ${striker ? 'ring-2 ring-[#b8f32b]' : 'ring-1 ring-white/25'}`}
        aria-hidden="true"
      >
        {/* Circle backdrop */}
        <circle cx="24" cy="24" r="24" fill="#0d152b" />

        {/* Jersey shoulders / bust */}
        <path d="M8 46C10 35 16.5 31 24 31C31.5 31 38 35 40 46H8Z" fill={bg} />
        <path d="M19.5 31L24 35.5L28.5 31" fill="#0a0f1f" fillOpacity="0.25" />

        {/* Jersey number on chest */}
        <text
          x="24"
          y="42.5"
          textAnchor="middle"
          fill={fg}
          fontSize="9"
          fontWeight="800"
          fontFamily="Barlow Condensed, Barlow, sans-serif"
        >
          #{jersey}
        </text>

        {/* Neck & face silhouette */}
        <rect x="20.5" y="25.5" width="7" height="6.5" rx="2.5" fill="#d9b292" />
        <circle cx="24" cy="20.5" r="8.5" fill="#e5c1a3" />

        {/* Helmet dome in team colour */}
        <path d="M14 20.5C14 13.5 18.5 9.5 24 9.5C29.5 9.5 34 13.5 34 20.5V22H14V20.5Z" fill={bg} />
        {/* Helmet side shade */}
        <path d="M24 9.5C29.5 9.5 34 13.5 34 20.5V22H26.5C27.5 15 26 11.5 24 9.5Z" fill={helmetShade} />
        {/* Helmet peak */}
        <path d="M13 19.5H35.5L36.5 21.8H12.5L13 19.5Z" fill={bg} stroke="#0a0f1f" strokeOpacity="0.35" strokeWidth="0.6" />
        {/* Initials emblem on helmet */}
        <text
          x="23.5"
          y="17.8"
          textAnchor="middle"
          fill={fg}
          fontSize="6.8"
          fontWeight="800"
          fontFamily="Barlow Condensed, Barlow, sans-serif"
        >
          {initials}
        </text>
        {/* Helmet protective grille */}
        <g stroke="#cbd5e1" strokeWidth="0.9" strokeLinecap="round" opacity="0.9">
          <line x1="17" y1="22.8" x2="31" y2="22.8" />
          <line x1="18" y1="25.2" x2="30" y2="25.2" />
          <line x1="21" y1="22" x2="21.5" y2="27" />
          <line x1="27" y1="22" x2="26.5" y2="27" />
        </g>

        {/* Role badge (bat or ball) */}
        {role !== 'none' && (
          <g transform="translate(32, 32)">
            <circle cx="7" cy="7" r="7" fill="#0a0f1f" stroke="#f4f7ff" strokeWidth="1" />
            {role === 'bat' ? (
              <g transform="rotate(35 7 7)">
                <rect x="6.1" y="2.2" width="1.8" height="3.2" rx="0.6" fill="#b8f32b" />
                <rect x="5.3" y="5.2" width="3.4" height="6.2" rx="0.9" fill="#f3d299" />
              </g>
            ) : (
              <g>
                <circle cx="7" cy="7" r="4.2" fill="#e11d2d" />
                <path d="M4.6 4.6C6.4 6.2 6.4 7.8 4.6 9.4" stroke="#fff4e6" strokeWidth="0.9" fill="none" strokeLinecap="round" />
                <path d="M9.4 4.6C7.6 6.2 7.6 7.8 9.4 9.4" stroke="#fff4e6" strokeWidth="0.9" fill="none" strokeLinecap="round" />
              </g>
            )}
          </g>
        )}
      </svg>
    </span>
  );
}
