import type { ReactNode } from 'react'
import { errorMessage } from '../../lib/apiError'
import { cn } from '../../lib/cn'
import { Card, CardBody, CardHeader } from './Card'
import { EmptyState, ErrorState } from './EmptyState'
import { Skeleton } from './Skeleton'

interface QueryState {
  isPending: boolean
  isError: boolean
  isFetching: boolean
  error: unknown
  refetch: () => unknown
}

/**
 * A card holding one chart or data block, with the loading / error / empty states every chart
 * shares. `isEmpty` is checked only once data is there. While a new range loads, the old content
 * stays (dimmed) instead of jumping to a skeleton.
 */
export function ChartCard({
  title,
  description,
  actions,
  query,
  isEmpty,
  emptyText,
  errorText = (e) => errorMessage(e, 'Could not load these numbers.'),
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
  /** The user-facing message for an error (switches on the backend code). */
  errorText?: (error: unknown) => string
  height?: string
  className?: string
  children: ReactNode
}) {
  return (
    <Card className={className} aria-busy={query.isFetching}>
      <CardHeader title={title} description={description} actions={actions} />
      <CardBody className="pt-3">
        {query.isPending ? (
          <div role="status" aria-label={`Loading ${title.toLowerCase()}`}>
            <Skeleton className={cn('w-full rounded-md', height)} />
          </div>
        ) : query.isError ? (
          <ErrorState message={errorText(query.error)} onRetry={() => void query.refetch()} retrying={query.isFetching} />
        ) : isEmpty ? (
          <EmptyState compact title="Nothing to show" text={emptyText} className={cn('justify-center', height)} />
        ) : (
          <div className={cn('transition-opacity duration-150 ease-out', query.isFetching && 'opacity-60')}>{children}</div>
        )}
      </CardBody>
    </Card>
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
