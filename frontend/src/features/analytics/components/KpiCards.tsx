import { Link } from 'react-router'
import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import { formatTaka } from '../../../lib/money'
import type { DateRange } from '../../../types/analytics'
import { analyticsErrorMessage, formatRate } from '../analyticsRange'
import { usePermissions } from '../../auth/usePermissions'
import { useOverview } from '../queries'

/** The headline numbers of the range, plus stock "now". */
export function KpiCards({ range }: { range: DateRange }) {
  const overview = useOverview(range)
  const { can } = usePermissions()

  if (overview.isPending) {
    return (
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4" role="status" aria-label="Loading headline numbers">
        {Array.from({ length: 8 }, (_, i) => (
          <div key={i} className="h-24 animate-pulse rounded-xl border border-slate-200 bg-white" />
        ))}
      </div>
    )
  }
  if (overview.isError) {
    return (
      <Alert tone="error">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span>{analyticsErrorMessage(overview.error)}</span>
          <Button variant="secondary" onClick={() => void overview.refetch()}>
            Try again
          </Button>
        </div>
      </Alert>
    )
  }

  const o = overview.data
  const cards: Array<{ label: string; value: string; hint: string; to?: string }> = [
    { label: 'Sales', value: formatTaka(o.sales), hint: `${o.orders} order${o.orders === 1 ? '' : 's'}, not counting cancelled` },
    { label: 'Delivered revenue', value: formatTaka(o.deliveredRevenue), hint: 'Orders delivered in this range' },
    { label: 'Average order', value: formatTaka(o.averageOrderValue), hint: 'Sales ÷ orders not cancelled' },
    { label: 'Delivery rate', value: formatRate(o.deliveryRate), hint: 'Delivered ÷ (delivered + returned)' },
    { label: 'Return to origin', value: formatRate(o.rtoRate), hint: 'Parcels the customer did not take' },
    { label: 'Courier success', value: formatRate(o.courierSuccessRate), hint: 'Shipments delivered of those finished' },
    { label: 'COD outstanding', value: formatTaka(o.codOutstanding), hint: 'Couriers owe you now', to: can('COD_VIEW') ? '/cod' : undefined },
    {
      label: 'Stock alerts',
      value: `${o.lowStock + o.outOfStock}`,
      hint: `${o.lowStock} low, ${o.outOfStock} out of stock now`,
      to: can('STOCK_VIEW') ? '/inventory' : undefined,
    },
  ]

  return (
    <dl className={overview.isFetching ? 'grid gap-3 opacity-60 transition-opacity sm:grid-cols-2 lg:grid-cols-4' : 'grid gap-3 sm:grid-cols-2 lg:grid-cols-4'}>
      {cards.map((c) => (
        <div key={c.label} className="rounded-xl border border-slate-200 bg-white p-4">
          <dt className="text-sm font-medium text-slate-500">{c.label}</dt>
          <dd className="mt-1 text-2xl font-semibold tabular-nums text-slate-900">{c.value}</dd>
          <dd className="mt-1 text-xs text-slate-500">
            {c.to ? (
              <Link to={c.to} className="hover:text-indigo-600 hover:underline">
                {c.hint}
              </Link>
            ) : (
              c.hint
            )}
          </dd>
        </div>
      ))}
    </dl>
  )
}
