import type { HTMLAttributes, ReactNode, TdHTMLAttributes, ThHTMLAttributes } from 'react'
import { cn } from '../../lib/cn'

/**
 * The dense data table (docs/UI.md §6). Rows ≥ 40px, 13px header labels, numbers right-aligned with
 * tabular digits (`numeric`). Put it inside a Card or use `TableContainer` for the border and the
 * horizontal scroll on narrow screens.
 */
export function TableContainer({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cn('overflow-x-auto rounded-lg border border-border bg-surface', className)}>{children}</div>
}

export function Table({ children, className, caption }: { children: ReactNode; className?: string; caption?: string }) {
  return (
    <table className={cn('w-full border-collapse text-left text-sm', className)}>
      {caption && <caption className="sr-only">{caption}</caption>}
      {children}
    </table>
  )
}

export function THead({ children }: { children: ReactNode }) {
  return <thead className="border-b border-border bg-surface-muted">{children}</thead>
}

export function TBody({ children }: { children: ReactNode }) {
  return <tbody className="divide-y divide-border">{children}</tbody>
}

export function Tr({ className, selected, interactive = true, ...rest }: HTMLAttributes<HTMLTableRowElement> & { selected?: boolean; interactive?: boolean }) {
  return (
    <tr
      className={cn(interactive && 'transition-colors duration-150 ease-out hover:bg-surface-muted', selected && 'bg-primary-soft hover:bg-primary-soft', className)}
      {...rest}
    />
  )
}

export function Th({ className, numeric, ...rest }: ThHTMLAttributes<HTMLTableCellElement> & { numeric?: boolean }) {
  return (
    <th
      scope="col"
      className={cn('h-9 whitespace-nowrap px-3 text-xs font-medium text-fg-muted first:pl-4 last:pr-4', numeric && 'text-right', className)}
      {...rest}
    />
  )
}

export function Td({ className, numeric, ...rest }: TdHTMLAttributes<HTMLTableCellElement> & { numeric?: boolean }) {
  return <td className={cn('h-10 px-3 py-2 align-middle text-fg first:pl-4 last:pr-4', numeric && 'text-right tabular-nums', className)} {...rest} />
}

/**
 * A table on medium screens and up, a stacked card list below: phones never scroll a wide table
 * sideways. Pass both renderings; only one is visible (the other is hidden with CSS, so screen
 * readers read one).
 */
export function ResponsiveTable({ table, cards }: { table: ReactNode; cards: ReactNode }) {
  return (
    <>
      <div className="hidden md:block">{table}</div>
      <div className="md:hidden">{cards}</div>
    </>
  )
}

/** The phone rendering of a table row. */
export function CardList({ children, label }: { children: ReactNode; label?: string }) {
  return (
    <ul className="divide-y divide-border overflow-hidden rounded-lg border border-border bg-surface" aria-label={label}>
      {children}
    </ul>
  )
}

export function CardListItem({ children, className }: { children: ReactNode; className?: string }) {
  return <li className={cn('px-4 py-3', className)}>{children}</li>
}
