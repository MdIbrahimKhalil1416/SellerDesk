import { useState } from 'react'
import { Bar, BarChart, CartesianGrid, LabelList, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { ChartCard, ChartTable } from '../../../components/ui/ChartCard'
import { Table, TBody, Td, Th, THead, Tr } from '../../../components/ui/Table'
import { Segmented } from '../../../components/ui/Tabs'
import { tooltipStyle, useChartColors } from '../../../lib/chartColors'
import { cn } from '../../../lib/cn'
import { formatTaka } from '../../../lib/money'
import type { DateRange } from '../../../types/analytics'
import { RETURN_KIND_LABELS, RETURN_REASON_LABELS } from '../../returns/returnLabels'
import { COURIER_LABELS } from '../../shipments/shipmentLabels'
import { analyticsErrorMessage, compactTaka, formatRate, FUNNEL_LABELS } from '../analyticsRange'
import { useCourierStats, useFunnel, useReturnStats, useTopProducts } from '../queries'

/** Long names would push the bars off the card: cut them for the axis (the table has them in full). */
function short(text: string, max = 18): string {
  return text.length > max ? `${text.slice(0, max - 1)}…` : text
}

export function TopProductsChart({ range }: { range: DateRange }) {
  const c = useChartColors()
  const AXIS = { fill: c.axis, fontSize: 12 }
  const [by, setBy] = useState<'revenue' | 'quantity'>('revenue')
  const top = useTopProducts(range, by)
  const rows = (top.data?.rows ?? []).map((r) => ({ name: short(r.productName), fullName: r.productName, revenue: r.revenue, quantity: r.quantity, orders: r.orders }))

  return (
    <ChartCard
      title="Top products"
      description="Orders not cancelled; revenue before the order discount."
      query={top}
      errorText={analyticsErrorMessage}
      isEmpty={rows.length === 0}
      emptyText="No products sold in this date range."
      height="h-80"
      actions={
        <Segmented
          label="Rank by"
          size="sm"
          value={by}
          onChange={setBy}
          items={[
            { value: 'revenue', label: 'Revenue' },
            { value: 'quantity', label: 'Units' },
          ]}
        />
      }
    >
      <div style={{ height: Math.max(160, rows.length * 32 + 40) }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 56, bottom: 4, left: 4 }}>
            <CartesianGrid stroke={c.grid} horizontal={false} />
            <XAxis type="number" tickFormatter={by === 'revenue' ? compactTaka : undefined} tick={AXIS} allowDecimals={false} />
            <YAxis type="category" dataKey="name" tick={AXIS} width={130} tickLine={false} />
            <Tooltip formatter={(value) => (by === 'revenue' ? formatTaka(Number(value)) : `${String(value)} units`)} {...tooltipStyle(c)} />
            <Bar dataKey={by} name={by === 'revenue' ? 'Revenue' : 'Units'} fill={c.series1} radius={[0, 4, 4, 0]}>
              <LabelList dataKey={by} position="right" fill={c.label} fontSize={12} formatter={(v) => (by === 'revenue' ? compactTaka(Number(v)) : String(v))} />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </div>
      <ChartTable
        caption="Top products"
        headers={['Product', 'Units', 'Revenue', 'Orders']}
        rows={rows.map((r) => [r.fullName, r.quantity, formatTaka(r.revenue), r.orders])}
      />
    </ChartCard>
  )
}

export function FunnelChart({ range }: { range: DateRange }) {
  const c = useChartColors()
  const AXIS = { fill: c.axis, fontSize: 12 }
  const funnel = useFunnel(range)
  const rows = (funnel.data?.steps ?? []).map((s) => ({ name: FUNNEL_LABELS[s.status], count: s.count, rate: s.rate, label: `${s.count} (${formatRate(s.rate)})` }))

  return (
    <ChartCard
      title="Order funnel"
      description="Orders created in this range and how far they got."
      query={funnel}
      errorText={analyticsErrorMessage}
      isEmpty={!!funnel.data && funnel.data.created === 0}
      emptyText="No orders created in this date range."
    >
      <div className="h-56" aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 96, bottom: 4, left: 4 }}>
            <XAxis type="number" hide allowDecimals={false} />
            <YAxis type="category" dataKey="name" tick={AXIS} width={80} tickLine={false} axisLine={false} />
            <Tooltip formatter={(value) => `${String(value)} orders`} {...tooltipStyle(c)} />
            <Bar dataKey="count" name="Orders" fill={c.series1} radius={[0, 4, 4, 0]}>
              <LabelList dataKey="label" position="right" fill={c.label} fontSize={12} />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </div>
      {funnel.data && (
        <>
          <p className="mt-2 text-sm text-fg-muted">
            {funnel.data.cancelledBeforeShipping} cancelled · {funnel.data.returned} returned · {funnel.data.stillOpen} still open
          </p>
          <ChartTable caption="Order funnel" headers={['Step', 'Orders', 'Of created']} rows={rows.map((r) => [r.name, r.count, formatRate(r.rate)])} />
        </>
      )}
    </ChartCard>
  )
}

export function ReturnReasonsChart({ range }: { range: DateRange }) {
  const c = useChartColors()
  const AXIS = { fill: c.axis, fontSize: 12 }
  const returns = useReturnStats(range)
  const rows = (returns.data?.byReason ?? []).map((r) => ({
    name: `${RETURN_REASON_LABELS[r.reason]} (${RETURN_KIND_LABELS[r.kind]})`,
    returns: r.returns,
    units: r.units,
    loss: r.loss,
  }))
  const data = returns.data

  return (
    <ChartCard
      title="Return reasons"
      description="Returns created in this range, by reason."
      query={returns}
      errorText={analyticsErrorMessage}
      isEmpty={rows.length === 0}
      emptyText="No returns in this date range."
    >
      {data && (
        <dl className="mb-3 grid grid-cols-3 gap-2 text-sm">
          <div>
            <dt className="text-fg-muted">Return to origin</dt>
            <dd className="font-semibold tabular-nums text-fg">
              {formatRate(data.rto.rate)} <span className="font-normal text-fg-muted">({data.rto.count}/{data.rto.base})</span>
            </dd>
          </div>
          <div>
            <dt className="text-fg-muted">After delivery</dt>
            <dd className="font-semibold tabular-nums text-fg">
              {formatRate(data.afterDelivery.rate)} <span className="font-normal text-fg-muted">({data.afterDelivery.count}/{data.afterDelivery.base})</span>
            </dd>
          </div>
          <div>
            <dt className="text-fg-muted">Shipping lost</dt>
            <dd className="font-semibold tabular-nums text-fg">{formatTaka(data.totalLoss)}</dd>
          </div>
        </dl>
      )}
      <div style={{ height: Math.max(120, rows.length * 32 + 40) }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 40, bottom: 4, left: 4 }}>
            <CartesianGrid stroke={c.grid} horizontal={false} />
            <XAxis type="number" tick={AXIS} allowDecimals={false} />
            <YAxis type="category" dataKey="name" tick={AXIS} width={170} tickLine={false} />
            <Tooltip formatter={(value) => `${String(value)} returns`} {...tooltipStyle(c)} />
            <Bar dataKey="returns" name="Returns" fill={c.series1} radius={[0, 4, 4, 0]}>
              <LabelList dataKey="returns" position="right" fill={c.label} fontSize={12} />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </div>
      <ChartTable
        caption="Return reasons"
        headers={['Reason', 'Returns', 'Units', 'Shipping lost']}
        rows={rows.map((r) => [r.name, r.returns, r.units, formatTaka(r.loss)])}
      />
    </ChartCard>
  )
}

export function CourierChart({ range }: { range: DateRange }) {
  const c = useChartColors()
  const AXIS = { fill: c.axis, fontSize: 12 }
  const couriers = useCourierStats(range)
  const rows = (couriers.data?.rows ?? []).map((r) => ({
    name: COURIER_LABELS[r.provider],
    delivered: r.delivered,
    returned: r.returned,
    successRate: r.successRate,
    codMismatches: r.codMismatches,
    collected: r.collected,
    averageDeliveryHours: r.averageDeliveryHours,
  }))

  return (
    <ChartCard
      title="Courier success"
      description="Shipments that finished in this range."
      query={couriers}
      errorText={analyticsErrorMessage}
      isEmpty={rows.length === 0}
      emptyText="No shipments were delivered or returned in this date range."
    >
      <div style={{ height: Math.max(120, rows.length * 44 + 64) }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 16, bottom: 4, left: 4 }}>
            <CartesianGrid stroke={c.grid} horizontal={false} />
            <XAxis type="number" tick={AXIS} allowDecimals={false} />
            <YAxis type="category" dataKey="name" tick={AXIS} width={90} tickLine={false} />
            <Tooltip formatter={(value, name) => [`${String(value)} shipments`, name]} {...tooltipStyle(c)} />
            <Legend wrapperStyle={{ fontSize: 12, color: c.label }} iconSize={10} />
            <Bar dataKey="delivered" name="Delivered" stackId="s" fill={c.series3} stroke={c.surface} strokeWidth={2} maxBarSize={24} />
            <Bar dataKey="returned" name="Returned" stackId="s" fill={c.series2} stroke={c.surface} strokeWidth={2} radius={[0, 4, 4, 0]} maxBarSize={24} />
          </BarChart>
        </ResponsiveContainer>
      </div>
      <div className="mt-3 overflow-x-auto">
        <Table caption="Courier success">
          <THead>
            <tr>
              <Th>Courier</Th>
              <Th numeric>Success</Th>
              <Th numeric>Collected</Th>
              <Th numeric>COD mismatches</Th>
              <Th numeric>Avg. delivery</Th>
            </tr>
          </THead>
          <TBody>
            {rows.map((r) => (
              <Tr key={r.name}>
                <Td className="font-medium">{r.name}</Td>
                <Td numeric>
                  {formatRate(r.successRate)} <span className="text-fg-subtle">({r.delivered}/{r.delivered + r.returned})</span>
                </Td>
                <Td numeric>{formatTaka(r.collected)}</Td>
                <Td numeric className={cn(r.codMismatches > 0 && 'font-semibold text-danger')}>{r.codMismatches}</Td>
                <Td numeric>{r.averageDeliveryHours === null ? '—' : `${r.averageDeliveryHours} h`}</Td>
              </Tr>
            ))}
          </TBody>
        </Table>
      </div>
    </ChartCard>
  )
}
