import type { ReactNode } from 'react'
import { cn } from '../../lib/cn'

export type PillTone = 'neutral' | 'info' | 'success' | 'warning' | 'danger'

const tones: Record<PillTone, { pill: string; dot: string }> = {
  neutral: { pill: 'border-border bg-surface-sunken text-fg-muted', dot: 'bg-fg-subtle' },
  info: { pill: 'border-primary-border bg-primary-soft text-primary', dot: 'bg-primary' },
  success: { pill: 'border-success-border bg-success-soft text-success', dot: 'bg-success' },
  warning: { pill: 'border-warning-border bg-warning-soft text-warning', dot: 'bg-warning' },
  danger: { pill: 'border-danger-border bg-danger-soft text-danger', dot: 'bg-danger' },
}

/**
 * The one status badge of the app: a label (always text, never color alone) with a tone and a dot.
 * Every feature maps its statuses to a tone (e.g. orderStatusTone) instead of its own colors.
 */
export function StatusPill({ tone = 'neutral', children, className, dot = true }: { tone?: PillTone; children: ReactNode; className?: string; dot?: boolean }) {
  const t = tones[tone]
  return (
    <span className={cn('inline-flex h-5 items-center gap-1.5 whitespace-nowrap rounded-sm border px-1.5 text-xs font-medium', t.pill, className)}>
      {dot && <span aria-hidden="true" className={cn('h-1.5 w-1.5 rounded-full', t.dot)} />}
      {children}
    </span>
  )
}
