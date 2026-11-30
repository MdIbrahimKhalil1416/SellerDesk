import type { ReactNode } from 'react'
import { cn } from '../../lib/cn'
import { Alert } from './Alert'
import { Button } from './Button'

/**
 * Nothing to show yet, or nothing matches the filters: an icon, a title, one line that says what to
 * do, and optionally the action that fixes it.
 */
export function EmptyState({
  icon,
  title,
  text,
  action,
  compact,
  className,
}: {
  icon?: ReactNode
  title: string
  text?: ReactNode
  action?: ReactNode
  /** Smaller, for inside a card. */
  compact?: boolean
  className?: string
}) {
  return (
    <div
      className={cn(
        'flex flex-col items-center rounded-lg border border-dashed border-border bg-surface text-center',
        compact ? 'px-4 py-8' : 'px-6 py-12',
        className,
      )}
    >
      {icon && <span className="mb-3 flex h-10 w-10 items-center justify-center rounded-md border border-border bg-surface-muted text-fg-muted">{icon}</span>}
      <h2 className="text-sm font-semibold text-fg">{title}</h2>
      {text && <p className="mt-1 max-w-sm text-[13px] text-fg-muted">{text}</p>}
      {action && <div className="mt-4">{action}</div>}
    </div>
  )
}

/** Loading failed: the message and a "Try again" that refetches. Stays until it works. */
export function ErrorState({ message, onRetry, retrying, className }: { message: string; onRetry?: () => void; retrying?: boolean; className?: string }) {
  return (
    <Alert tone="error" className={className}>
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span>{message}</span>
        {onRetry && (
          <Button variant="secondary" size="sm" onClick={onRetry} loading={retrying}>
            Try again
          </Button>
        )}
      </div>
    </Alert>
  )
}
