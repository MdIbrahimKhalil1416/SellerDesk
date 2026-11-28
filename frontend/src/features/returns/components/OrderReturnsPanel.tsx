import { useState } from 'react'
import { Link, useNavigate } from 'react-router'
import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import { Spinner } from '../../../components/ui/Spinner'
import { formatTaka } from '../../../lib/money'
import type { Order } from '../../../types/order'
import type { CreateReturnRequest } from '../../../types/return'
import { usePermissions } from '../../auth/usePermissions'
import { formatDateTime } from '../../orders/orderLabels'
import { useCreateReturn, useOrderReturns } from '../queries'
import { RETURN_KIND_LABELS, RETURN_REASON_LABELS } from '../returnLabels'
import { itemErrorsOf, returnErrorMessage } from '../returnErrors'
import { CreateReturnDialog } from './ReturnDialogs'
import { ReturnStatusBadge } from './ReturnStatusBadge'

/**
 * The returns card on the order page: the order's returns (RETURN_VIEW) and "Create return"
 * (RETURN_MANAGE). Offered only when the server would accept it: a DELIVERED order, or a SHIPPED
 * order without an active courier booking, with units left to return. Hidden for other orders
 * that never had a return.
 *
 * @param hasActiveShipment the courier still has the parcel: its RETURNED event creates the return
 */
export function OrderReturnsPanel({ order, hasActiveShipment }: { order: Order; hasActiveShipment: boolean }) {
  const { can } = usePermissions()
  const navigate = useNavigate()
  const canView = can('RETURN_VIEW')
  const returns = useOrderReturns(order.id, canView)
  const create = useCreateReturn(order.id)
  const [open, setOpen] = useState(false)

  const unitsLeft = order.items.reduce((sum, i) => sum + i.returnableQuantity, 0)
  const statusAllows = order.status === 'DELIVERED' || (order.status === 'SHIPPED' && !hasActiveShipment)
  const canCreate = can('RETURN_MANAGE') && statusAllows && unitsLeft > 0
  const list = returns.data ?? []

  if (!canView && !canCreate) return null
  if (canView && returns.isSuccess && list.length === 0 && !canCreate) return null

  function onConfirm(body: CreateReturnRequest) {
    create.mutate(body, {
      onSuccess: (r) => {
        setOpen(false)
        void navigate(`/returns/${r.id}`)
      },
    })
  }

  return (
    <section className="rounded-xl border border-slate-200 bg-white p-4 sm:p-5">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="font-semibold text-slate-900">Returns</h2>
        {canCreate && (
          <Button
            variant="secondary"
            onClick={() => {
              create.reset()
              setOpen(true)
            }}
          >
            Create return
          </Button>
        )}
      </div>

      {order.status === 'SHIPPED' && hasActiveShipment && can('RETURN_MANAGE') && (
        <p className="mt-2 text-sm text-slate-500">The parcel is with the courier. If it comes back, the return is created automatically.</p>
      )}

      {canView &&
        (returns.isPending ? (
          <p className="mt-3 flex items-center gap-2 text-sm text-slate-500" role="status">
            <Spinner /> Loading…
          </p>
        ) : returns.isError ? (
          <Alert tone="error" className="mt-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span>{returnErrorMessage(returns.error, 'Could not load the returns.')}</span>
              <Button variant="secondary" onClick={() => void returns.refetch()}>
                Try again
              </Button>
            </div>
          </Alert>
        ) : list.length === 0 ? (
          <p className="mt-2 text-sm text-slate-500">No returns for this order.</p>
        ) : (
          <ul className="mt-3 divide-y divide-slate-100 text-sm">
            {list.map((r) => (
              <li key={r.id} className="py-2">
                <Link to={`/returns/${r.id}`} className="flex flex-wrap items-center justify-between gap-2 hover:text-indigo-600">
                  <span className="flex flex-wrap items-center gap-2">
                    <ReturnStatusBadge status={r.status} />
                    <span className="text-slate-900">
                      {r.units} unit{r.units === 1 ? '' : 's'} · {RETURN_REASON_LABELS[r.reason]}
                    </span>
                    <span className="text-xs text-slate-500">{RETURN_KIND_LABELS[r.kind]}</span>
                  </span>
                  <span className="text-xs text-slate-500">
                    {r.returnShippingLoss !== null && `${formatTaka(r.returnShippingLoss)} loss · `}
                    {formatDateTime(r.createdAt)}
                  </span>
                </Link>
              </li>
            ))}
          </ul>
        ))}

      {open && (
        <CreateReturnDialog
          open
          items={order.items}
          busy={create.isPending}
          error={create.isError && itemErrorsOf(create.error).size === 0 ? returnErrorMessage(create.error, 'Could not create the return.') : null}
          itemErrors={create.isError ? itemErrorsOf(create.error) : undefined}
          onConfirm={onConfirm}
          onClose={() => setOpen(false)}
        />
      )}
    </section>
  )
}
