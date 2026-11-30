import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { cn } from '../../lib/cn'
import { ArrowLeftIcon } from '../icons'

/**
 * The top of every page (docs/UI.md §5): optional back link, title (the page's only h1), a
 * description or meta line, and the page's actions on the right (wrapping under the title on
 * phones). At most one primary button among the actions.
 */
export function PageHeader({
  title,
  description,
  actions,
  back,
  meta,
  className,
}: {
  title: ReactNode
  description?: ReactNode
  actions?: ReactNode
  /** e.g. { to: '/orders', label: 'Orders' } */
  back?: { to: string; label: string }
  /** Status pills etc. next to the title. */
  meta?: ReactNode
  className?: string
}) {
  return (
    <header className={cn('mb-5 flex flex-wrap items-end justify-between gap-x-6 gap-y-3', className)}>
      <div className="min-w-0">
        {back && (
          <Link to={back.to} className="mb-1.5 inline-flex items-center gap-1 text-[13px] font-medium text-fg-muted hover:text-fg">
            <ArrowLeftIcon size={14} /> {back.label}
          </Link>
        )}
        <div className="flex flex-wrap items-center gap-2">
          <h1 className="text-xl font-semibold tracking-tight text-fg">{title}</h1>
          {meta}
        </div>
        {description && <div className="mt-1 text-sm text-fg-muted">{description}</div>}
      </div>
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </header>
  )
}

/** A filter row under the page header: wraps on phones, aligned to the bottom of the inputs. */
export function FilterBar({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cn('mb-4 flex flex-wrap items-end gap-3', className)}>{children}</div>
}
