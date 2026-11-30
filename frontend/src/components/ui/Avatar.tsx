import { cn } from '../../lib/cn'
import { initialsOf } from '../../lib/initials'

/** A person's initials (decorative: the name is always shown or read next to it). */
export function Avatar({ name, size = 'md', className }: { name: string | null | undefined; size?: 'sm' | 'md'; className?: string }) {
  return (
    <span
      aria-hidden="true"
      className={cn(
        'inline-flex shrink-0 items-center justify-center rounded-full border border-primary-border bg-primary-soft font-semibold text-primary',
        size === 'sm' ? 'h-7 w-7 text-[11px]' : 'h-8 w-8 text-xs',
        className,
      )}
    >
      {initialsOf(name)}
    </span>
  )
}
