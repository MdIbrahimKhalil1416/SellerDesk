import { Bar, CartesianGrid, ComposedChart, Legend, Line, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { cn } from '../../../lib/cn'
import { formatTaka } from '../../../lib/money'
import type { DateRange, Granularity } from '../../../types/analytics'
import { bucketLabel, CHART_COLORS, compactTaka, daysIn, GRANULARITY_LABELS, MAX_DAILY_DAYS } from '../analyticsRange'
import { useSales } from '../queries'
import { ChartCard, ChartTable } from './ChartCard'

const GRANULARITIES: Granularity[] = ['DAY', 'WEEK', 'MONTH']

/** Sales (orders created, not cancelled) as bars and delivered revenue as a line, per bucket. */
export function SalesChart({ range, granularity, onGranularity }: { range: DateRange; granularity: Granularity; onGranularity: (g: Granularity) => void }) {
  const sales = useSales(range, granularity)
  const rows = (sales.data?.buckets ?? []).map((b) => ({
    label: bucketLabel(b.start, granularity) + (b.partial ? ' (so far)' : ''),
    sales: b.sales,
    deliveredRevenue: b.deliveredRevenue,
    orders: b.orders,
  }))
  const isEmpty = !!sales.data && sales.data.totals.orders === 0 && sales.data.totals.deliveredOrders === 0
  const dayDisabled = daysIn(range) > MAX_DAILY_DAYS

  return (
    <ChartCard
      title="Sales over time"
      description="Bars: sales of orders created (not cancelled). Line: revenue of orders delivered."
      query={sales}
      isEmpty={isEmpty}
      emptyText="No orders in this date range yet."
      actions={
        <div className="flex gap-1 rounded-lg bg-slate-100 p-1" role="radiogroup" aria-label="Group by">
          {GRANULARITIES.map((g) => {
            const disabled = g === 'DAY' && dayDisabled
            return (
              <button
                key={g}
                type="button"
                role="radio"
                aria-checked={g === granularity}
                disabled={disabled}
                title={disabled ? `Days are possible for at most ${MAX_DAILY_DAYS} days` : undefined}
                onClick={() => onGranularity(g)}
                className={cn(
                  'rounded-md px-3 py-1 text-sm font-medium disabled:cursor-not-allowed disabled:opacity-40',
                  g === granularity ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900',
                )}
              >
                {GRANULARITY_LABELS[g]}
              </button>
            )
          })}
        </div>
      }
    >
      <div className="h-72" aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <ComposedChart data={rows} margin={{ top: 8, right: 8, bottom: 8, left: 8 }}>
            <CartesianGrid stroke={CHART_COLORS.grid} vertical={false} />
            <XAxis dataKey="label" tick={{ fill: CHART_COLORS.axis, fontSize: 12 }} tickLine={false} minTickGap={16} />
            <YAxis
              tickFormatter={compactTaka}
              tick={{ fill: CHART_COLORS.axis, fontSize: 12 }}
              tickLine={false}
              axisLine={false}
              width={64}
              label={{ value: 'Taka', angle: -90, position: 'insideLeft', fill: CHART_COLORS.axis, fontSize: 12 }}
            />
            <Tooltip formatter={(value, name) => [formatTaka(Number(value)), name]} />
            <Legend />
            <Bar dataKey="sales" name="Sales" fill={CHART_COLORS.primary} radius={[3, 3, 0, 0]} />
            <Line dataKey="deliveredRevenue" name="Delivered revenue" stroke={CHART_COLORS.secondary} strokeWidth={2} dot={rows.length <= 31} />
          </ComposedChart>
        </ResponsiveContainer>
      </div>
      {sales.data && (
        <>
          <p className="mt-2 text-sm text-slate-600">
            Total <span className="font-semibold tabular-nums text-slate-900">{formatTaka(sales.data.totals.sales)}</span> from{' '}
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
