import { Card, CardBody, CardHeader } from '../../../components/ui/Card'
import { ErrorState } from '../../../components/ui/EmptyState'
import { Skeleton, StatSkeleton } from '../../../components/ui/Skeleton'
import { StatCard, StatGrid } from '../../../components/ui/StatCard'
import { cn } from '../../../lib/cn'
import { formatTaka } from '../../../lib/money'
import type { ProfitSummary } from '../../../types/profit'
import { formatRate } from '../../analytics/analyticsRange'
import { formatCost, profitErrorMessage } from '../profitLabels'

interface SummaryQuery {
  data: ProfitSummary | undefined
  isPending: boolean
  isError: boolean
  isFetching: boolean
  error: unknown
  refetch: () => unknown
}

/** Headline cards for one range. */
export function ProfitSummaryCards({ summary }: { summary: SummaryQuery }) {
  if (summary.isPending) return <StatSkeleton label="Loading profit" />
  if (summary.isError || !summary.data) {
    return <ErrorState message={profitErrorMessage(summary.error)} onRetry={() => void summary.refetch()} retrying={summary.isFetching} />
  }

  const s = summary.data
  const loss = s.netProfit < 0
  return (
    <StatGrid busy={summary.isFetching}>
      <StatCard label={loss ? 'Net loss' : 'Net profit'} value={formatTaka(s.netProfit)} hint="After goods, courier, returns and expenses" tone={loss ? 'danger' : undefined} />
      <StatCard label="Revenue" value={formatTaka(s.revenue)} hint={`${s.includedOrders} delivered order${s.includedOrders === 1 ? '' : 's'} counted`} />
      <StatCard label="Gross profit" value={formatTaka(s.grossProfit)} hint={`Margin ${formatRate(s.grossMarginBasisPoints)} (revenue − cost of goods)`} />
      <StatCard label="Expenses" value={formatTaka(s.expenses)} hint="Ads, packaging, salary, rent, …" />
    </StatGrid>
  )
}

/**
 * The calculation step by step, so a seller can check it by hand: revenue minus each cost group
 * equals the net profit. Every line is text (no chart), and minus signs make the direction clear
 * without relying on color.
 */
export function ProfitBreakdown({ summary }: { summary: SummaryQuery }) {
  const s = summary.data
  return (
    <Card aria-busy={summary.isFetching}>
      <CardHeader title="How the profit is calculated" description="Delivered orders by delivery date; returns by the day they were received; expenses by their date." />
      <CardBody className="pt-2">
        {summary.isPending ? (
          <div role="status" aria-label="Loading the breakdown" className="space-y-3 pt-1">
            {Array.from({ length: 6 }, (_, i) => (
              <Skeleton key={i} className="h-8 w-full" />
            ))}
          </div>
        ) : !s ? (
          <p className="text-[13px] text-fg-muted">Not available.</p>
        ) : (
          <dl className={cn('divide-y divide-border text-sm transition-opacity duration-150', summary.isFetching && 'opacity-60')}>
            <Line label="Revenue" detail="Order totals: items − discount + delivery charge" value={formatTaka(s.revenue)} />
            <Line label="Cost of goods" detail="Cost price of the units sold, when the order was taken" value={formatCost(s.costOfGoods)} />
            <Line
              label="Courier charges"
              detail={`Delivery ${formatTaka(s.courierCharges)} + COD fee ${formatTaka(s.codFees)}`}
              value={formatCost(s.courierCharges + s.codFees)}
            />
            <Line
              label="Return losses"
              detail={`Return shipping ${formatTaka(s.returnFees)} + damaged ${formatTaka(s.damagedCost)} + lost ${formatTaka(s.missingCost)} · ${s.includedReturns} return${s.includedReturns === 1 ? '' : 's'}`}
              value={formatCost(s.returnFees + s.damagedCost + s.missingCost)}
            />
            <Line label="Expenses" detail="Not archived, by expense date" value={formatCost(s.expenses)} />
            <div className="flex items-baseline justify-between gap-3 pt-3">
              <dt className="font-semibold text-fg">{s.netProfit < 0 ? 'Net loss' : 'Net profit'}</dt>
              <dd className={cn('text-lg font-semibold tabular-nums', s.netProfit < 0 ? 'text-danger' : 'text-fg')}>{formatTaka(s.netProfit)}</dd>
            </div>
          </dl>
        )}
        {s && s.afterDeliveryReturns.count > 0 && (
          <p className="mt-3 text-xs text-fg-subtle">
            {s.afterDeliveryReturns.count} return{s.afterDeliveryReturns.count === 1 ? '' : 's'} after delivery ({s.afterDeliveryReturns.units} unit
            {s.afterDeliveryReturns.units === 1 ? '' : 's'}): refunds to customers are not recorded yet, so their sale still counts as revenue.
          </p>
        )}
      </CardBody>
    </Card>
  )
}

function Line({ label, detail, value }: { label: string; detail: string; value: string }) {
  return (
    <div className="flex items-baseline justify-between gap-3 py-2.5">
      <dt>
        <span className="text-fg">{label}</span>
        <span className="block text-xs text-fg-subtle">{detail}</span>
      </dt>
      <dd className="whitespace-nowrap tabular-nums text-fg">{value}</dd>
    </div>
  )
}
