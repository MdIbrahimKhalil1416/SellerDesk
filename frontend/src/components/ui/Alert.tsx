import type { ReactNode } from 'react'
import { cn } from '../../lib/cn'
import { ErrorIcon, InfoIcon, SuccessIcon, WarningIcon } from '../icons'

type Tone = 'error' | 'success' | 'info' | 'warning'

const tones: Record<Tone, string> = {
  error: 'border-danger-border bg-danger-soft text-danger',
  success: 'border-success-border bg-success-soft text-success',
  info: 'border-primary-border bg-primary-soft text-primary',
  warning: 'border-warning-border bg-warning-soft text-warning',
}

const icons: Record<Tone, ReactNode> = {
  error: <ErrorIcon />,
  success: <SuccessIcon />,
  info: <InfoIcon />,
  warning: <WarningIcon />,
}

/**
 * An inline message. Errors are announced (role="alert"); the others are polite status.
 * The icon and the text say the tone too, never the color alone.
 */
export function Alert({ tone = 'info', title, children, className }: { tone?: Tone; title?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <div role={tone === 'error' ? 'alert' : 'status'} className={cn('flex gap-2.5 rounded-md border px-3 py-2.5 text-sm', tones[tone], className)}>
      <span className="mt-0.5">{icons[tone]}</span>
      <div className="min-w-0 flex-1 text-fg">
        {title && <p className="font-medium">{title}</p>}
        {children}
      </div>
    </div>
  )
}
