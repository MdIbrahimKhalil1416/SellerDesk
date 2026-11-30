import { useState } from 'react'
import { ChartCard } from '../../../components/ui/ChartCard'
import { Select } from '../../../components/ui/Select'
import { Table, TBody, Td, Th, THead, Tr } from '../../../components/ui/Table'
import { Segmented } from '../../../components/ui/Tabs'
import { cn } from '../../../lib/cn'
import { formatTaka } from '../../../lib/money'
import type { DateRange } from '../../../types/analytics'
import type { MarginLevel, MarginSort } from '../../../types/profit'
import { formatRate } from '../../analytics/analyticsRange'
import { profitErrorMessage } from '../profitLabels'
import { useProductMargins } from '../queries'

const SORT_OPTIONS: Array<{ value: MarginSort; label: string }> = [
  { value: 'grossProfit', label: 'Gross profit' },
  { value: 'revenue', label: 'Revenue' },
  { value: 'margin', label: 'Margin %' },
]

/**
 * Gross margin per product or variant: line totals (before the order discount) minus the cost of
 * the units sold. Only orders whose cost is known; units sold without a cost are listed under it.
 */
export function ProductMarginTable({ range }: { range: DateRange }) {
  const [level, setLevel] = useState<MarginLevel>('product')
  const [sort, setSort] = useState<MarginSort>('grossProfit')
  const margins = useProductMargins(range, level, sort)
  const rows = margins.data?.rows ?? []
  const uncosted = margins.data?.uncosted ?? []
  const variant = level === 'variant'

  return (
    <ChartCard
      title="Margin per product"
      description="Delivered orders with a known cost. Revenue before the order discount; courier fees are not split per product."
      query={margins}
      isEmpty={rows.length === 0 && uncosted.length === 0}
      emptyText="No delivered orders in this date range."
      errorText={(e) => profitErrorMessage(e)}
      height="h-48"
      actions={
        <>
          <Segmented
            label="Show per"
            size="sm"
            value={level}
            onChange={setLevel}
            items={[
              { value: 'product', label: 'Products' },
              { value: 'variant', label: 'Variants' },
            ]}
          />
          <Select label="Sort by" hideLabel value={sort} onChange={(e) => setSort(e.target.value as MarginSort)} options={SORT_OPTIONS} className="w-36" />
        </>
      }
    >
      {rows.length === 0 ? (
        <p className="text-[13px] text-fg-muted">No product in this range has a known cost yet.</p>
      ) : (
        <div className="-mx-4 overflow-x-auto sm:-mx-5">
          <Table caption={`Margin per ${level}, sorted by ${SORT_OPTIONS.find((o) => o.value === sort)?.label}`} className="min-w-[560px]">
            <THead>
              <tr>
                <Th>{variant ? 'Variant' : 'Product'}</Th>
                <Th numeric>Units</Th>
                <Th numeric>Revenue</Th>
                <Th numeric>Cost</Th>
                <Th numeric>Gross profit</Th>
                <Th numeric>Margin</Th>
              </tr>
            </THead>
            <TBody>
              {rows.map((r) => (
                <Tr key={r.variantId ?? r.productId}>
                  <Td className="font-medium">
                    {r.name}
                    {variant && (
                      <span className="block text-xs font-normal text-fg-subtle">
                        {r.variantName} · {r.sku}
                      </span>
                    )}
                  </Td>
                  <Td numeric>{r.quantity}</Td>
                  <Td numeric>{formatTaka(r.revenue)}</Td>
                  <Td numeric>{formatTaka(r.cost)}</Td>
                  <Td numeric className={cn('font-medium', r.grossProfit < 0 && 'text-danger')}>{formatTaka(r.grossProfit)}</Td>
                  <Td numeric className={cn((r.marginBasisPoints ?? 0) < 0 && 'text-danger')}>{formatRate(r.marginBasisPoints)}</Td>
                </Tr>
              ))}
            </TBody>
          </Table>
        </div>
      )}
      {uncosted.length > 0 && (
        <div className="mt-4 rounded-md border border-warning-border bg-warning-soft p-3 text-sm">
          <p className="font-medium text-fg">Sold without a known cost (not in the margins above)</p>
          <ul className="mt-1 space-y-0.5 text-fg-muted">
            {uncosted.map((u) => (
              <li key={u.variantId ?? u.productId} className="flex justify-between gap-3 tabular-nums">
                <span>
                  {u.name}
                  {variant && u.sku ? ` · ${u.sku}` : ''}
                </span>
                <span>
                  {u.excludedUnits} unit{u.excludedUnits === 1 ? '' : 's'} · {formatTaka(u.excludedRevenue)}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </ChartCard>
  )
}
