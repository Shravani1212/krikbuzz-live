import type { ConnectionStatus } from '../types';

export function ConnectionPill({ status }: { status: ConnectionStatus }) {
  const styles: Record<ConnectionStatus, { wrap: string; dot: string; label: string }> = {
    live: {
      wrap: 'border-emerald-500/40 bg-emerald-500/15 text-emerald-300',
      dot: 'bg-emerald-400 animate-pulse',
      label: 'LIVE',
    },
    connecting: {
      wrap: 'border-amber-500/40 bg-amber-500/15 text-amber-200',
      dot: 'bg-amber-400 animate-pulse',
      label: 'Connecting',
    },
    reconnecting: {
      wrap: 'border-amber-500/50 bg-amber-500/20 text-amber-200',
      dot: 'bg-amber-400 animate-ping',
      label: 'Reconnecting',
    },
    offline: {
      wrap: 'border-red-500/40 bg-red-500/15 text-red-200',
      dot: 'bg-red-400',
      label: 'Offline',
    },
  };
  const cfg = styles[status];
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-semibold tracking-wide ${cfg.wrap}`}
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
        <div
          key={i}
          className="animate-pulse rounded-xl border border-emerald-900/50 bg-[#0F1C18] p-4"
        >
          <div className="flex items-center gap-3">
            <div className="h-9 w-9 rounded-full bg-emerald-900/60" />
            <div className="flex-1 space-y-2">
              <div className="h-3.5 w-2/5 rounded bg-emerald-900/60" />
              <div className="h-3 w-4/5 rounded bg-emerald-950" />
            </div>
          </div>
        </div>
      ))}
    </div>
  );
}

export function EmptyState({ title, description }: { title: string; description: string }) {
  return (
    <div className="rounded-xl border border-dashed border-emerald-800/60 bg-[#0B1512] p-8 text-center">
      <p className="text-base font-semibold text-slate-100">{title}</p>
      <p className="mt-1 text-sm text-slate-300">{description}</p>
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
      className="rounded-xl border border-red-500/40 bg-red-950/30 p-4 text-sm text-red-100"
    >
      <p className="font-medium">{message}</p>
      {onRetry && (
        <button
          type="button"
          onClick={onRetry}
          className="mt-3 inline-flex items-center rounded-lg border border-red-400/50 bg-red-500/20 px-3 py-1.5 text-xs font-semibold text-red-100 hover:bg-red-500/30"
        >
          Retry
        </button>
      )}
    </div>
  );
}
