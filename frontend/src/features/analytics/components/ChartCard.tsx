import type { ReactNode } from 'react'
import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import { cn } from '../../../lib/cn'
import { analyticsErrorMessage } from '../analyticsRange'

interface QueryState {
  isPending: boolean
  isError: boolean
  isFetching: boolean
  error: unknown
  refetch: () => unknown
}

/**
 * One analytics card: title, optional actions, and the loading / error / empty states every
 * chart shares. `isEmpty` is checked only once data is there.
 */
export function ChartCard({
  title,
  description,
  actions,
  query,
  isEmpty,
  emptyText,
  height = 'h-72',
  className,
  children,
}: {
  title: string
  description?: string
  actions?: ReactNode
  query: QueryState
  isEmpty: boolean
  emptyText: string
  height?: string
  className?: string
  children: ReactNode
}) {
  return (
    <section className={cn('rounded-xl border border-slate-200 bg-white p-4', className)} aria-busy={query.isFetching}>
      <div className="mb-3 flex flex-wrap items-start justify-between gap-2">
        <div>
          <h2 className="font-semibold text-slate-900">{title}</h2>
          {description && <p className="text-xs text-slate-500">{description}</p>}
        </div>
        {actions}
      </div>
      {query.isPending ? (
        <div className={cn('animate-pulse rounded-lg bg-slate-100', height)} role="status" aria-label={`Loading ${title.toLowerCase()}`} />
      ) : query.isError ? (
        <Alert tone="error">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>{analyticsErrorMessage(query.error)}</span>
            <Button variant="secondary" onClick={() => void query.refetch()}>
              Try again
            </Button>
          </div>
        </Alert>
      ) : isEmpty ? (
        <div className={cn('flex items-center justify-center rounded-lg border border-dashed border-slate-300 p-4 text-center text-sm text-slate-500', height)}>
          {emptyText}
        </div>
      ) : (
        <div className={cn(query.isFetching && 'opacity-60 transition-opacity')}>{children}</div>
      )}
    </section>
  )
}

/**
 * The chart's numbers as a table for screen readers (a chart is a picture to them). Visually
 * hidden; the chart above it is aria-hidden so nothing is read twice.
 */
export function ChartTable({ caption, headers, rows }: { caption: string; headers: string[]; rows: Array<Array<string | number>> }) {
  return (
    <table className="sr-only">
      <caption>{caption}</caption>
      <thead>
        <tr>
          {headers.map((h) => (
            <th key={h} scope="col">
              {h}
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        {rows.map((row, i) => (
          <tr key={i}>
            {row.map((cell, j) => (j === 0 ? <th key={j} scope="row">{cell}</th> : <td key={j}>{cell}</td>))}
          </tr>
        ))}
      </tbody>
    </table>
  )
}
