import { cn } from '../../lib/cn'

export type LiveState = 'online' | 'connecting' | 'offline'

const styles: Record<LiveState, { dot: string; label: string }> = {
  online: { dot: 'bg-success', label: 'Live updates on' },
  connecting: { dot: 'bg-warning animate-pulse', label: 'Connecting to live updates' },
  offline: { dot: 'bg-fg-subtle', label: 'Live updates off: refreshing every 30 seconds' },
}

/**
 * Small connection dot for the top bar (docs/modules/REALTIME.md §6). Color is never the only
 * signal: the state is in the tooltip and for screen readers, and `showLabel` prints it.
 */
export function LiveIndicator({ state, showLabel = false, className }: { state: LiveState; showLabel?: boolean; className?: string }) {
  const s = styles[state]
  return (
    <span className={cn('inline-flex items-center gap-1.5 px-1.5 text-xs text-fg-muted', className)} title={s.label} role="status">
      <span aria-hidden="true" className={cn('h-2 w-2 rounded-full', s.dot)} />
      {showLabel ? <span>{s.label}</span> : <span className="sr-only">{s.label}</span>}
    </span>
  )
}
