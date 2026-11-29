import { useState } from 'react'
import { Bar, BarChart, CartesianGrid, LabelList, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { cn } from '../../../lib/cn'
import { formatTaka } from '../../../lib/money'
import type { DateRange } from '../../../types/analytics'
import { RETURN_KIND_LABELS, RETURN_REASON_LABELS } from '../../returns/returnLabels'
import { COURIER_LABELS } from '../../shipments/shipmentLabels'
import { CHART_COLORS, compactTaka, formatRate, FUNNEL_LABELS } from '../analyticsRange'
import { useCourierStats, useFunnel, useReturnStats, useTopProducts } from '../queries'
import { ChartCard, ChartTable } from './ChartCard'

const AXIS = { fill: CHART_COLORS.axis, fontSize: 12 }

/** Long names would push the bars off the card: cut them for the axis (the table has them in full). */
function short(text: string, max = 18): string {
  return text.length > max ? `${text.slice(0, max - 1)}…` : text
}

export function TopProductsChart({ range }: { range: DateRange }) {
  const [by, setBy] = useState<'revenue' | 'quantity'>('revenue')
  const top = useTopProducts(range, by)
  const rows = (top.data?.rows ?? []).map((r) => ({ name: short(r.productName), fullName: r.productName, revenue: r.revenue, quantity: r.quantity, orders: r.orders }))

  return (
    <ChartCard
      title="Top products"
      description="Orders not cancelled; revenue before the order discount."
      query={top}
      isEmpty={rows.length === 0}
      emptyText="No products sold in this date range."
      height="h-80"
      actions={
        <div className="flex gap-1 rounded-lg bg-slate-100 p-1" role="radiogroup" aria-label="Rank by">
          {(['revenue', 'quantity'] as const).map((v) => (
            <button
              key={v}
              type="button"
              role="radio"
              aria-checked={by === v}
              onClick={() => setBy(v)}
              className={cn('rounded-md px-3 py-1 text-sm font-medium', by === v ? 'bg-white text-slate-900 shadow-sm' : 'text-slate-600 hover:text-slate-900')}
            >
              {v === 'revenue' ? 'Revenue' : 'Units'}
            </button>
          ))}
        </div>
      }
    >
      <div style={{ height: Math.max(160, rows.length * 32 + 40) }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 56, bottom: 4, left: 4 }}>
            <CartesianGrid stroke={CHART_COLORS.grid} horizontal={false} />
            <XAxis type="number" tickFormatter={by === 'revenue' ? compactTaka : undefined} tick={AXIS} allowDecimals={false} />
            <YAxis type="category" dataKey="name" tick={AXIS} width={130} tickLine={false} />
            <Tooltip formatter={(value) => (by === 'revenue' ? formatTaka(Number(value)) : `${String(value)} units`)} />
            <Bar dataKey={by} name={by === 'revenue' ? 'Revenue' : 'Units'} fill={CHART_COLORS.primary} radius={[0, 3, 3, 0]}>
              <LabelList dataKey={by} position="right" fill={CHART_COLORS.axis} fontSize={12} formatter={(v) => (by === 'revenue' ? compactTaka(Number(v)) : String(v))} />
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
  const funnel = useFunnel(range)
  const rows = (funnel.data?.steps ?? []).map((s) => ({ name: FUNNEL_LABELS[s.status], count: s.count, rate: s.rate, label: `${s.count} (${formatRate(s.rate)})` }))

  return (
    <ChartCard
      title="Order funnel"
      description="Orders created in this range and how far they got."
      query={funnel}
      isEmpty={!!funnel.data && funnel.data.created === 0}
      emptyText="No orders created in this date range."
    >
      <div className="h-56" aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 96, bottom: 4, left: 4 }}>
            <XAxis type="number" hide allowDecimals={false} />
            <YAxis type="category" dataKey="name" tick={AXIS} width={80} tickLine={false} axisLine={false} />
            <Tooltip formatter={(value) => `${String(value)} orders`} />
            <Bar dataKey="count" name="Orders" fill={CHART_COLORS.primary} radius={[0, 3, 3, 0]}>
              <LabelList dataKey="label" position="right" fill={CHART_COLORS.axis} fontSize={12} />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </div>
      {funnel.data && (
        <>
          <p className="mt-2 text-sm text-slate-600">
            {funnel.data.cancelledBeforeShipping} cancelled · {funnel.data.returned} returned · {funnel.data.stillOpen} still open
          </p>
          <ChartTable caption="Order funnel" headers={['Step', 'Orders', 'Of created']} rows={rows.map((r) => [r.name, r.count, formatRate(r.rate)])} />
        </>
      )}
    </ChartCard>
  )
}

export function ReturnReasonsChart({ range }: { range: DateRange }) {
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
      isEmpty={rows.length === 0}
      emptyText="No returns in this date range."
    >
      {data && (
        <dl className="mb-3 grid grid-cols-3 gap-2 text-sm">
          <div>
            <dt className="text-slate-500">Return to origin</dt>
            <dd className="font-semibold tabular-nums text-slate-900">
              {formatRate(data.rto.rate)} <span className="font-normal text-slate-500">({data.rto.count}/{data.rto.base})</span>
            </dd>
          </div>
          <div>
            <dt className="text-slate-500">After delivery</dt>
            <dd className="font-semibold tabular-nums text-slate-900">
              {formatRate(data.afterDelivery.rate)} <span className="font-normal text-slate-500">({data.afterDelivery.count}/{data.afterDelivery.base})</span>
            </dd>
          </div>
          <div>
            <dt className="text-slate-500">Shipping lost</dt>
            <dd className="font-semibold tabular-nums text-slate-900">{formatTaka(data.totalLoss)}</dd>
          </div>
        </dl>
      )}
      <div style={{ height: Math.max(120, rows.length * 32 + 40) }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 40, bottom: 4, left: 4 }}>
            <CartesianGrid stroke={CHART_COLORS.grid} horizontal={false} />
            <XAxis type="number" tick={AXIS} allowDecimals={false} />
            <YAxis type="category" dataKey="name" tick={AXIS} width={170} tickLine={false} />
            <Tooltip formatter={(value) => `${String(value)} returns`} />
            <Bar dataKey="returns" name="Returns" fill={CHART_COLORS.warning} radius={[0, 3, 3, 0]}>
              <LabelList dataKey="returns" position="right" fill={CHART_COLORS.axis} fontSize={12} />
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
      isEmpty={rows.length === 0}
      emptyText="No shipments were delivered or returned in this date range."
    >
      <div style={{ height: Math.max(120, rows.length * 44 + 64) }} aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 16, bottom: 4, left: 4 }}>
            <CartesianGrid stroke={CHART_COLORS.grid} horizontal={false} />
            <XAxis type="number" tick={AXIS} allowDecimals={false} />
            <YAxis type="category" dataKey="name" tick={AXIS} width={90} tickLine={false} />
            <Tooltip formatter={(value, name) => [`${String(value)} shipments`, name]} />
            <Legend />
            <Bar dataKey="delivered" name="Delivered" stackId="s" fill={CHART_COLORS.secondary}>
              <LabelList dataKey="delivered" position="center" fill="#ffffff" fontSize={12} />
            </Bar>
            <Bar dataKey="returned" name="Returned" stackId="s" fill={CHART_COLORS.danger}>
              <LabelList dataKey="returned" position="center" fill="#ffffff" fontSize={12} />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </div>
      <table className="mt-2 w-full text-left text-sm">
        <caption className="sr-only">Courier success</caption>
        <thead className="text-xs text-slate-500">
          <tr>
            <th scope="col" className="py-1 font-medium">Courier</th>
            <th scope="col" className="py-1 text-right font-medium">Success</th>
            <th scope="col" className="py-1 text-right font-medium">Collected</th>
            <th scope="col" className="py-1 text-right font-medium">COD mismatches</th>
            <th scope="col" className="py-1 text-right font-medium">Avg. delivery</th>
          </tr>
        </thead>
        <tbody className="tabular-nums text-slate-800">
          {rows.map((r) => (
            <tr key={r.name} className="border-t border-slate-100">
              <th scope="row" className="py-1.5 font-medium">{r.name}</th>
              <td className="py-1.5 text-right">
                {formatRate(r.successRate)} <span className="text-slate-500">({r.delivered}/{r.delivered + r.returned})</span>
              </td>
              <td className="py-1.5 text-right">{formatTaka(r.collected)}</td>
              <td className={cn('py-1.5 text-right', r.codMismatches > 0 && 'font-semibold text-red-700')}>{r.codMismatches}</td>
              <td className="py-1.5 text-right">{r.averageDeliveryHours === null ? '—' : `${r.averageDeliveryHours} h`}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </ChartCard>
  )
}
