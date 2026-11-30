import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { cn } from '../../lib/cn'

/**
 * One headline number: label, value (tabular), and a hint or link underneath. `tone="danger"`
 * colors the value (e.g. a loss); the label always says what it is, never the color alone.
 */
export function StatCard({ label, value, hint, to, tone, className }: { label: ReactNode; value: ReactNode; hint?: ReactNode; to?: string; tone?: 'danger' | 'success'; className?: string }) {
  return (
    <div className={cn('rounded-lg border border-border bg-surface p-4', className)}>
      <dt className="text-[13px] font-medium text-fg-muted">{label}</dt>
      <dd className={cn('mt-1.5 text-2xl font-semibold tabular-nums tracking-tight', tone === 'danger' ? 'text-danger' : tone === 'success' ? 'text-success' : 'text-fg')}>{value}</dd>
      {hint && (
        <dd className="mt-1 text-xs text-fg-subtle">
          {to ? (
            <Link to={to} className="text-primary hover:underline">
              {hint}
            </Link>
          ) : (
            hint
          )}
        </dd>
      )}
    </div>
  )
}

/** A responsive grid of StatCards (a definition list for screen readers). */
export function StatGrid({ children, className, busy }: { children: ReactNode; className?: string; busy?: boolean }) {
  return (
    <dl className={cn('grid gap-3 sm:grid-cols-2 lg:grid-cols-4', busy && 'opacity-60 transition-opacity duration-150', className)} aria-busy={busy || undefined}>
      {children}
    </dl>
  )
}
