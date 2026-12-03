import { Link } from 'react-router'
import { Card, CardBody, CardHeader } from '../../components/ui/Card'
import { ErrorState } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { StatCard, StatGrid } from '../../components/ui/StatCard'
import { StatusPill } from '../../components/ui/StatusPill'
import { errorMessage } from '../../lib/apiError'
import { formatDateTime } from '../orders/orderLabels'
import { usePlatformStats } from './queries'

export function PlatformStatsPage() {
  const statsQuery = usePlatformStats()

  if (statsQuery.isLoading) {
    return (
      <div className="space-y-5">
        <PageHeader title="Platform overview" description="Cross-shop counts, plans, and approval backlog." />
        <ListSkeleton rows={4} />
      </div>
    )
  }

  if (statsQuery.isError || !statsQuery.data) {
    return (
      <div className="space-y-5">
        <PageHeader title="Platform overview" />
        <ErrorState
          message={errorMessage(statsQuery.error, 'Could not load platform statistics.')}
          onRetry={() => void statsQuery.refetch()}
        />
      </div>
    )
  }

  const stats = statsQuery.data

  return (
    <div className="space-y-6">
      <PageHeader
        title="Platform overview"
        description={`Snapshot computed ${formatDateTime(stats.computedAt)} (cached up to 5 minutes).`}
        actions={
          <div className="flex gap-2">
            <Link
              to="/platform/shops"
              className="inline-flex h-9 items-center rounded-md border border-border bg-surface px-3.5 text-sm font-medium text-fg hover:bg-surface-sunken"
            >
              Browse shops
            </Link>
            <Link
              to="/platform/plan-requests"
              className="inline-flex h-9 items-center rounded-md bg-primary px-3.5 text-sm font-medium text-primary-fg hover:bg-primary-hover"
            >
              Review upgrades ({stats.pendingPlanRequests})
            </Link>
          </div>
        }
      />

      <StatGrid>
        <StatCard
          label="Total shops"
          value={stats.shops.total}
          hint={`${stats.shops.active} active · ${stats.shops.suspended} suspended`}
          to="/platform/shops"
        />
        <StatCard
          label="New shops (30 days)"
          value={stats.newShopsLast30Days}
          hint="Registered in last 30 days"
        />
        <StatCard
          label="Orders this month"
          value={stats.ordersThisMonth}
          hint={`${stats.ordersToday} today (Asia/Dhaka)`}
        />
        <StatCard
          label="Pending upgrades"
          value={stats.pendingPlanRequests}
          tone={stats.pendingPlanRequests > 0 ? 'danger' : undefined}
          hint="Open upgrade queue"
          to="/platform/plan-requests"
        />
      </StatGrid>

      <Card>
        <CardHeader
          title="Shops by plan"
          description="Distribution across subscription tiers."
          divider
        />
        <CardBody>
          <div className="grid gap-4 sm:grid-cols-3">
            <div className="rounded-md border border-border bg-surface-muted p-4">
              <div className="flex items-center justify-between">
                <span className="text-sm font-medium text-fg">Free</span>
                <StatusPill tone="neutral">FREE</StatusPill>
              </div>
              <p className="mt-2 text-2xl font-semibold tabular-nums text-fg">{stats.plans.FREE ?? 0}</p>
            </div>
            <div className="rounded-md border border-border bg-surface-muted p-4">
              <div className="flex items-center justify-between">
                <span className="text-sm font-medium text-fg">Starter</span>
                <StatusPill tone="info">STARTER</StatusPill>
              </div>
              <p className="mt-2 text-2xl font-semibold tabular-nums text-fg">{stats.plans.STARTER ?? 0}</p>
            </div>
            <div className="rounded-md border border-border bg-surface-muted p-4">
              <div className="flex items-center justify-between">
                <span className="text-sm font-medium text-fg">Pro</span>
                <StatusPill tone="success">PRO</StatusPill>
              </div>
              <p className="mt-2 text-2xl font-semibold tabular-nums text-fg">{stats.plans.PRO ?? 0}</p>
            </div>
          </div>
        </CardBody>
      </Card>
    </div>
  )
}
