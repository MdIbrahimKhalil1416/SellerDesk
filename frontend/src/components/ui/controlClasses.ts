import { cn } from '../../lib/cn'

/** Classes shared by every text-like control (input, textarea, select). */
export function controlClasses(invalid?: boolean) {
  return cn(
    'block w-full rounded-md border bg-surface px-3 text-sm text-fg shadow-xs outline-none transition-colors duration-150 ease-out',
    'focus-visible:outline-2 focus-visible:outline-offset-0',
    'disabled:cursor-not-allowed disabled:bg-surface-sunken disabled:text-fg-muted read-only:bg-surface-muted',
    invalid ? 'border-danger focus-visible:outline-danger' : 'border-border-strong focus-visible:border-primary focus-visible:outline-focus',
  )
}
