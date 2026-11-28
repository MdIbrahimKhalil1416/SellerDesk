import type { InputHTMLAttributes } from 'react'
import { cn } from '../../../lib/cn'

/**
 * A small whole-number field for a row of a table ("2" units). The label is for screen readers
 * only: the row itself says what it counts.
 */
export function CountInput({ label, invalid, className, ...rest }: { label: string; invalid?: boolean } & Omit<
  InputHTMLAttributes<HTMLInputElement>,
  'type' | 'inputMode'
>) {
  return (
    <input
      type="text"
      inputMode="numeric"
      autoComplete="off"
      aria-label={label}
      aria-invalid={invalid ? true : undefined}
      className={cn(
        'block w-16 rounded-lg border bg-white px-2 py-1.5 text-right text-sm tabular-nums text-slate-900 shadow-sm outline-none transition focus:ring-2',
        invalid ? 'border-red-400 focus:border-red-500 focus:ring-red-100' : 'border-slate-300 focus:border-indigo-500 focus:ring-indigo-100',
        className,
      )}
      {...rest}
    />
  )
}
