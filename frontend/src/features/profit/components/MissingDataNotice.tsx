import { useState } from 'react'
import { Link } from 'react-router'
import { WarningIcon } from '../../../components/icons'
import { Button } from '../../../components/ui/Button'
import { Pagination } from '../../../components/ui/Pagination'
import { Spinner } from '../../../components/ui/Spinner'
import { Table, TBody, Td, Th, THead, Tr } from '../../../components/ui/Table'
import { formatTaka } from '../../../lib/money'
import type { DateRange } from '../../../types/analytics'
import type { ExcludedReason, ProfitSummary } from '../../../types/profit'
import { usePermissions } from '../../auth/usePermissions'
import { formatDateTime } from '../../orders/orderLabels'
import { profitErrorMessage } from '../profitLabels'
import { useExcludedOrders } from '../queries'

const REASON_LABELS: Record<ExcludedReason, string> = {
  COST_UNKNOWN: 'No cost price',
  FEES_UNKNOWN: 'No courier fees',
}

/**
 * Orders and returns that are NOT in the profit number, with why and how to fix it. Shown only when
 * something was left out; profit is exact for what it covers, never guessed (docs/modules/PROFIT.md §4.2).
 */
export function MissingDataNotice({ summary, range }: { summary: ProfitSummary; range: DateRange }) {
  const { can } = usePermissions()
  const [open, setOpen] = useState(false)
  const [page, setPage] = useState(0)
  const excluded = useExcludedOrders(range, page, open)
  const o = summary.excludedOrders
  const r = summary.excludedReturns
  if (o.count === 0 && r.count === 0) return null

  const link = 'font-medium text-fg underline underline-offset-2 hover:text-primary'
  return (
    <section className="rounded-lg border border-warning-border bg-warning-soft p-4 text-sm text-fg" aria-labelledby="missing-data-title">
      <div className="flex gap-2.5">
        <span className="mt-0.5 text-warning">
          <WarningIcon />
        </span>
        <div className="min-w-0 flex-1">
          <h2 id="missing-data-title" className="font-semibold">
            Some sales are not in this profit
          </h2>
          <ul className="mt-2 list-disc space-y-1 pl-5 text-fg-muted">
            {o.costUnknown.count > 0 && (
              <li>
                <strong className="font-medium text-fg">
                  {o.costUnknown.count} delivered order{o.costUnknown.count === 1 ? '' : 's'} ({formatTaka(o.costUnknown.revenue)})
                </strong>{' '}
                have an item without a cost price. They are left out instead of being counted as free.{' '}
                {can('PRODUCT_EDIT') ? (
                  <>
                    Set cost prices on your{' '}
                    <Link to="/products" className={link}>
                      products
                    </Link>{' '}
                    so new orders are counted. Orders already taken keep the cost they had.
                  </>
                ) : (
                  'Ask the shop owner to set cost prices on the products, so new orders are counted.'
                )}
              </li>
            )}
            {o.feesUnknown.count > 0 && (
              <li>
                <strong className="font-medium text-fg">
                  {o.feesUnknown.count} delivered order{o.feesUnknown.count === 1 ? '' : 's'} ({formatTaka(o.feesUnknown.revenue)})
                </strong>{' '}
                have no courier fees (shipped by hand, or the courier did not report them).{' '}
                {can('COD_MANAGE') && (
                  <>
                    Courier fees can be entered on the{' '}
                    <Link to="/cod" className={link}>
                      COD page
                    </Link>
                    .
                  </>
                )}
              </li>
            )}
            {r.lossNotEntered > 0 && (
              <li>
                {r.lossNotEntered} received return{r.lossNotEntered === 1 ? '' : 's'} without a return shipping loss: enter it on the{' '}
                {can('RETURN_VIEW') ? (
                  <Link to="/returns?status=RECEIVED" className={link}>
                    return
                  </Link>
                ) : (
                  'return'
                )}{' '}
                to count it.
              </li>
            )}
            {r.costUnknown > 0 && (
              <li>
                {r.costUnknown} return{r.costUnknown === 1 ? '' : 's'} with damaged or lost items whose cost price is unknown.
              </li>
            )}
          </ul>
          {o.count > 0 && (
            <Button variant="secondary" size="sm" className="mt-3" onClick={() => setOpen((v) => !v)} aria-expanded={open} aria-controls="excluded-orders">
              {open ? 'Hide these orders' : `Show the ${o.count} order${o.count === 1 ? '' : 's'}`}
            </Button>
          )}
        </div>
      </div>
      {open && (
        <div id="excluded-orders" className="mt-3 overflow-x-auto rounded-md border border-border bg-surface">
          {excluded.isPending ? (
            <p role="status" className="flex items-center gap-2 p-3 text-fg-muted">
              <Spinner /> Loading…
            </p>
          ) : excluded.isError ? (
            <p className="p-3 text-danger">{profitErrorMessage(excluded.error, 'Could not load the orders.')}</p>
          ) : (
            <>
              <Table caption="Delivered orders left out of profit">
                <THead>
                  <tr>
                    <Th>Order</Th>
                    <Th>Delivered</Th>
                    <Th numeric>Total</Th>
                    <Th>Missing</Th>
                  </tr>
                </THead>
                <TBody>
                  {excluded.data.content.map((row) => (
                    <Tr key={row.orderId}>
                      <Td className="font-medium tabular-nums">
                        {can('ORDER_VIEW') ? (
                          <Link to={`/orders/${row.orderId}`} className="text-primary hover:underline">
                            {row.orderNumber}
                          </Link>
                        ) : (
                          row.orderNumber
                        )}
                      </Td>
                      <Td className="text-fg-muted">{formatDateTime(row.deliveredAt)}</Td>
                      <Td numeric>{formatTaka(row.total)}</Td>
                      <Td>{row.reasons.map((x) => REASON_LABELS[x]).join(', ')}</Td>
                    </Tr>
                  ))}
                </TBody>
              </Table>
              <div className="px-3 pb-3">
                <Pagination page={excluded.data.page} totalPages={excluded.data.totalPages} loading={excluded.isFetching} onPage={setPage} />
              </div>
            </>
          )}
        </div>
      )}
    </section>
  )
}
