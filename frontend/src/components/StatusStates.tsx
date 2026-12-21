import type { ConnectionStatus } from '../types';

export function ConnectionPill({ status }: { status: ConnectionStatus }) {
  const styles: Record<ConnectionStatus, { wrap: string; dot: string; label: string }> = {
    live: {
      wrap: 'border-[var(--accent-green)]/40 bg-[var(--accent-green)]/12 text-[var(--accent-green-strong)] dark:text-[#b7eb9e]',
      dot: 'bg-[var(--accent-green)] animate-pulse',
      label: 'Live',
    },
    connecting: {
      wrap: 'border-[var(--accent-amber)]/40 bg-[var(--accent-amber-soft)] text-[var(--accent-amber-text)]',
      dot: 'bg-[#f59e0b] animate-pulse',
      label: 'Connecting',
    },
    reconnecting: {
      wrap: 'border-[var(--accent-amber)]/50 bg-[var(--accent-amber-soft)] text-[var(--accent-amber-text)]',
      dot: 'bg-[#f59e0b] animate-ping',
      label: 'Reconnecting',
    },
    offline: {
      wrap: 'border-[var(--accent-red)]/40 bg-[var(--accent-red-soft)] text-[var(--accent-red-text)]',
      dot: 'bg-[var(--accent-red)]',
      label: 'Offline',
    },
  };
  const cfg = styles[status];
  return (
    <span
      className={`inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-xs font-semibold tracking-wide ${cfg.wrap}`}
      aria-label={`Connection status: ${cfg.label}`}
    >
      <span className={`h-2 w-2 rounded-full ${cfg.dot}`} aria-hidden="true" />
      {cfg.label}
    </span>
  );
}

export function LoadingSkeleton({ rows = 4 }: { rows?: number }) {
  return (
    <div className="space-y-3" role="status" aria-label="Loading content">
      <span className="sr-only">Loading...</span>
      {Array.from({ length: rows }).map((_, i) => (
        <div key={i} className="kb-card animate-pulse rounded-card p-4">
          <div className="flex items-center gap-3">
            <div className="h-10 w-10 rounded-full bg-cardSubtle" />
            <div className="flex-1 space-y-2">
              <div className="h-3.5 w-2/5 rounded-full bg-cardSubtle" />
              <div className="h-3 w-4/5 rounded-full bg-cardSubtle" />
            </div>
          </div>
        </div>
      ))}
    </div>
  );
}

const EMPTY_ART: Record<
  'stumps' | 'bat' | 'ball' | 'corner',
  { src: string; className: string }
> = {
  stumps: { src: '/images/stumps.svg', className: 'h-20 w-16' },
  bat: { src: '/images/bat.svg', className: 'h-20 w-10 rotate-[22deg]' },
  ball: { src: '/images/cricket-ball.svg', className: 'h-16 w-16' },
  corner: { src: '/images/corner-art.svg', className: 'h-28 w-36' },
};

export function EmptyState({
  title,
  description,
  illustration,
}: {
  title: string;
  description: string;
  illustration?: 'stumps' | 'bat' | 'ball' | 'corner';
}) {
  const art = illustration ? EMPTY_ART[illustration] : null;
  return (
    <div className="rounded-card border border-dashed border-line bg-card/70 p-8 text-center shadow-soft">
      {art && (
        <img
          src={art.src}
          alt=""
          aria-hidden="true"
          draggable={false}
          className={`mx-auto mb-3 select-none object-contain opacity-90 drop-shadow-sm ${art.className}`}
        />
      )}
      <p className="text-base font-bold text-fg">{title}</p>
      <p className="mt-1 text-sm text-muted">{description}</p>
    </div>
  );
}

export function ErrorState({
  message,
  onRetry,
}: {
  message: string;
  onRetry?: () => void;
}) {
  return (
    <div
      role="alert"
      className="rounded-card border border-[var(--accent-red)]/35 bg-[var(--accent-red-soft)] p-4 text-sm text-[var(--accent-red-text)]"
    >
      <p className="font-semibold">{message}</p>
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="mt-3 inline-flex items-center rounded-xl bg-[var(--accent-red-strong)] px-3.5 py-1.5 text-xs font-bold text-white transition hover:opacity-90"
        >
          Retry
        </button>
      )}
    </div>
  );
}
