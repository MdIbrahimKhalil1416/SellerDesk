import type { HTMLAttributes, ReactNode } from 'react'
import { cn } from '../../lib/cn'

/** A bordered surface (no shadow, 8px radius). The building block of every page section. */
export function Card({ className, children, ...rest }: HTMLAttributes<HTMLElement> & { children: ReactNode }) {
  return (
    <section className={cn('rounded-lg border border-border bg-surface', className)} {...rest}>
      {children}
    </section>
  )
}

/** Title (h2), optional description, actions on the right; a divider underneath when `divider`. */
export function CardHeader({
  title,
  description,
  actions,
  divider,
  className,
}: {
  title: ReactNode
  description?: ReactNode
  actions?: ReactNode
  divider?: boolean
  className?: string
}) {
  return (
    <div className={cn('flex flex-wrap items-start justify-between gap-x-4 gap-y-2 px-4 pt-4 sm:px-5', divider ? 'border-b border-border pb-3' : 'pb-1', className)}>
      <div className="min-w-0">
        <h2 className="text-[15px] font-semibold text-fg">{title}</h2>
        {description && <p className="mt-0.5 text-[13px] text-fg-muted">{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  )
}

export function CardBody({ className, children }: { className?: string; children: ReactNode }) {
  return <div className={cn('px-4 py-4 sm:px-5', className)}>{children}</div>
}

/** A label/value list inside a card ("Phone · 01712…"). */
export function DescriptionList({ items, className }: { items: Array<{ label: ReactNode; value: ReactNode }>; className?: string }) {
  return (
    <dl className={cn('grid gap-x-6 gap-y-3 sm:grid-cols-2', className)}>
      {items.map((item, i) => (
        <div key={i} className="min-w-0">
          <dt className="text-xs font-medium text-fg-subtle">{item.label}</dt>
          <dd className="mt-0.5 break-words text-sm text-fg">{item.value}</dd>
        </div>
      ))}
    </dl>
  )
}
