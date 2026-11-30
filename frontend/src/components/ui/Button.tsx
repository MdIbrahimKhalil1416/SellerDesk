import type { ButtonHTMLAttributes, Ref } from 'react'
import { cn } from '../../lib/cn'
import { Spinner } from './Spinner'

type Variant = 'primary' | 'secondary' | 'ghost' | 'danger'
type Size = 'sm' | 'md' | 'lg'

interface ButtonProps extends ButtonHTMLAttributes<HTMLButtonElement> {
  /** primary: the one main action of a view · secondary: everything else · ghost: low-emphasis, inline · danger: destructive confirm. */
  variant?: Variant
  /** sm 32px (tables, toolbars) · md 36px (default) · lg 40px (auth forms). */
  size?: Size
  /** Shows a spinner and disables the button (prevents double submits). */
  loading?: boolean
  fullWidth?: boolean
  /** React 19: refs are plain props on function components (e.g. to focus the button). */
  ref?: Ref<HTMLButtonElement>
}

const variants: Record<Variant, string> = {
  primary: 'bg-primary-solid text-fg-on-solid shadow-xs hover:bg-primary-solid-hover disabled:opacity-55',
  secondary: 'border border-border-strong/60 bg-surface text-fg shadow-xs hover:bg-surface-muted disabled:text-fg-subtle',
  ghost: 'text-primary hover:bg-primary-soft disabled:text-fg-subtle',
  danger: 'bg-danger-solid text-fg-on-solid shadow-xs hover:bg-danger-solid-hover disabled:opacity-55',
}

const sizes: Record<Size, string> = {
  sm: 'h-8 gap-1.5 px-2.5 text-[13px]',
  md: 'h-9 gap-2 px-3.5 text-sm',
  lg: 'h-10 gap-2 px-4 text-sm',
}

/** The only button of the app (docs/UI.md §6). Icon-only buttons need an `aria-label`. */
export function Button({ variant = 'primary', size = 'md', loading = false, fullWidth, disabled, className, children, type = 'button', ...rest }: ButtonProps) {
  return (
    <button
      type={type}
      disabled={disabled || loading}
      aria-busy={loading || undefined}
      className={cn(
        'inline-flex shrink-0 items-center justify-center whitespace-nowrap rounded-md font-medium transition-colors duration-150 ease-out',
        'disabled:cursor-not-allowed',
        variants[variant],
        sizes[size],
        fullWidth && 'w-full',
        className,
      )}
      {...rest}
    >
      {loading && <Spinner />}
      {children}
    </button>
  )
}
