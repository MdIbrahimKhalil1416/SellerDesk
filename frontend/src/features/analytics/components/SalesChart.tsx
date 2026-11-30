import { Bar, CartesianGrid, ComposedChart, Legend, Line, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { ChartCard, ChartTable } from '../../../components/ui/ChartCard'
import { Segmented } from '../../../components/ui/Tabs'
import { tooltipStyle, useChartColors } from '../../../lib/chartColors'
import { formatTaka } from '../../../lib/money'
import type { DateRange, Granularity } from '../../../types/analytics'
import { analyticsErrorMessage, bucketLabel, compactTaka, daysIn, GRANULARITY_LABELS, MAX_DAILY_DAYS } from '../analyticsRange'
import { useSales } from '../queries'

const GRANULARITIES: Granularity[] = ['DAY', 'WEEK', 'MONTH']

/**
 * Sales (orders created, not cancelled) as bars and delivered revenue as a line, per bucket. Two
 * series → a legend; one y-axis (both are taka).
 */
export function SalesChart({ range, granularity, onGranularity }: { range: DateRange; granularity: Granularity; onGranularity: (g: Granularity) => void }) {
  const sales = useSales(range, granularity)
  const c = useChartColors()
  const rows = (sales.data?.buckets ?? []).map((b) => ({
    label: bucketLabel(b.start, granularity) + (b.partial ? ' (so far)' : ''),
    sales: b.sales,
    deliveredRevenue: b.deliveredRevenue,
    orders: b.orders,
  }))
  const isEmpty = !!sales.data && sales.data.totals.orders === 0 && sales.data.totals.deliveredOrders === 0
  const dayDisabled = daysIn(range) > MAX_DAILY_DAYS
  const axis = { fill: c.axis, fontSize: 12 }

  return (
    <ChartCard
      title="Sales over time"
      description="Bars: sales of orders created (not cancelled). Line: revenue of orders delivered."
      query={sales}
      isEmpty={isEmpty}
      emptyText="No orders in this date range yet."
      errorText={analyticsErrorMessage}
      actions={
        <Segmented
          label="Group by"
          size="sm"
          value={granularity}
          onChange={onGranularity}
          items={GRANULARITIES.map((g) => ({
            value: g,
            label: GRANULARITY_LABELS[g],
            disabled: g === 'DAY' && dayDisabled,
            title: g === 'DAY' && dayDisabled ? `Days are possible for at most ${MAX_DAILY_DAYS} days` : undefined,
          }))}
        />
      }
    >
      <div className="h-72" aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <ComposedChart data={rows} margin={{ top: 8, right: 8, bottom: 0, left: 0 }}>
            <CartesianGrid stroke={c.grid} vertical={false} />
            <XAxis dataKey="label" tick={axis} tickLine={false} axisLine={{ stroke: c.grid }} minTickGap={16} />
            <YAxis tickFormatter={compactTaka} tick={axis} tickLine={false} axisLine={false} width={56} />
            <Tooltip formatter={(value, name) => [formatTaka(Number(value)), name]} {...tooltipStyle(c)} />
            <Legend wrapperStyle={{ fontSize: 12, color: c.label }} iconSize={10} />
            <Bar dataKey="sales" name="Sales" fill={c.series1} radius={[4, 4, 0, 0]} maxBarSize={28} />
            <Line dataKey="deliveredRevenue" name="Delivered revenue" stroke={c.series2} strokeWidth={2} dot={rows.length <= 31 ? { r: 3, strokeWidth: 0, fill: c.series2 } : false} />
          </ComposedChart>
        </ResponsiveContainer>
      </div>
      {sales.data && (
        <>
          <p className="mt-3 text-[13px] text-fg-muted">
            Total <span className="font-semibold tabular-nums text-fg">{formatTaka(sales.data.totals.sales)}</span> from{' '}
            {sales.data.totals.orders - sales.data.totals.cancelled} orders · {sales.data.totals.cancelled} cancelled · COD collected{' '}
            <span className="tabular-nums">{formatTaka(sales.data.totals.codCollected)}</span>
          </p>
          <ChartTable
            caption="Sales over time"
            headers={['Period', 'Orders', 'Sales', 'Delivered revenue']}
            rows={rows.map((r) => [r.label, r.orders, formatTaka(r.sales), formatTaka(r.deliveredRevenue)])}
          />
        </>
      )}
    </ChartCard>
  )
}
