import { ErrorState } from '../../../components/ui/EmptyState'
import { StatSkeleton } from '../../../components/ui/Skeleton'
import { StatCard, StatGrid } from '../../../components/ui/StatCard'
import { formatTaka } from '../../../lib/money'
import type { DateRange } from '../../../types/analytics'
import { usePermissions } from '../../auth/usePermissions'
import { analyticsErrorMessage, formatRate } from '../analyticsRange'
import { useOverview } from '../queries'

/** The headline numbers of the range, plus stock "now". */
export function KpiCards({ range }: { range: DateRange }) {
  const overview = useOverview(range)
  const { can } = usePermissions()

  if (overview.isPending) return <StatSkeleton count={8} label="Loading headline numbers" />
  if (overview.isError) {
    return <ErrorState message={analyticsErrorMessage(overview.error)} onRetry={() => void overview.refetch()} retrying={overview.isFetching} />
  }

  const o = overview.data
  return (
    <StatGrid busy={overview.isFetching}>
      <StatCard label="Sales" value={formatTaka(o.sales)} hint={`${o.orders} order${o.orders === 1 ? '' : 's'}, not counting cancelled`} />
      <StatCard label="Delivered revenue" value={formatTaka(o.deliveredRevenue)} hint="Orders delivered in this range" />
      <StatCard label="Average order" value={formatTaka(o.averageOrderValue)} hint="Sales ÷ orders not cancelled" />
      <StatCard label="Delivery rate" value={formatRate(o.deliveryRate)} hint="Delivered ÷ (delivered + returned)" />
      <StatCard label="Return to origin" value={formatRate(o.rtoRate)} hint="Parcels the customer did not take" />
      <StatCard label="Courier success" value={formatRate(o.courierSuccessRate)} hint="Shipments delivered of those finished" />
      <StatCard label="COD outstanding" value={formatTaka(o.codOutstanding)} hint="Couriers owe you now" to={can('COD_VIEW') ? '/cod' : undefined} />
      <StatCard
        label="Stock alerts"
        value={`${o.lowStock + o.outOfStock}`}
        hint={`${o.lowStock} low, ${o.outOfStock} out of stock now`}
        to={can('STOCK_VIEW') ? '/inventory' : undefined}
      />
    </StatGrid>
  )
}
