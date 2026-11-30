import { cn } from '../../lib/cn'

/** A small spinner in the current text color. Decorative: pair it with text or aria-busy. */
export function Spinner({ className }: { className?: string }) {
  return (
    <span
      aria-hidden="true"
      className={cn('inline-block h-4 w-4 shrink-0 animate-spin rounded-full border-2 border-current border-t-transparent', className)}
    />
  )
}
