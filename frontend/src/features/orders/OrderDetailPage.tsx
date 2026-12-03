import { useState } from 'react'
import { Link, useParams } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { ResourceError } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { RiskBadge } from '../../components/ui/RiskBadge'
import { DetailSkeleton } from '../../components/ui/Skeleton'
import { useBreadcrumb } from '../../layouts/breadcrumbStore'
import { getApiError } from '../../lib/apiError'
import { cn } from '../../lib/cn'
import { formatTaka } from '../../lib/money'
import type { Order, OrderAction } from '../../types/order'
import type { SendShipmentRequest } from '../../types/shipment'
import { usePermissions } from '../auth/usePermissions'
import { ZONE_LABELS } from '../customers/customerForm'
import { OrderReturnsPanel } from '../returns/components/OrderReturnsPanel'
import { SendToCourierDialog } from '../shipments/components/ShipmentDialogs'
import { ShipmentPanel } from '../shipments/components/ShipmentPanel'
import { useOrderShipments, useSendShipment } from '../shipments/queries'
import { COURIER_LABELS, isActiveShipment } from '../shipments/shipmentLabels'
import { rejectedFieldsOf, shipmentErrorMessage } from '../shipments/shipmentErrors'
import { CancelDialog, ReturnDialog, ShipDialog } from './components/ActionDialogs'
import { MoneyLines } from './components/MoneyLines'
import { OrderDocumentButtons } from './components/OrderDocumentButtons'
import { OrderStatusBadge } from './components/OrderStatusBadge'
import { OrderTimeline } from './components/OrderTimeline'
import { ACTION_LABELS, formatDateTime, SOURCE_LABELS } from './orderLabels'
import { errorCodeOf, orderErrorMessage, shortItemsOf } from './orderErrors'
import { useOrder, useOrderAction, type OrderActionInput } from './queries'

/** /orders/:id (ORDER_VIEW). */
export function OrderDetailPage() {
  const { id = '' } = useParams()
  const order = useOrder(id)
  useBreadcrumb(order.data?.orderNumber)

  if (order.isPending) return <DetailSkeleton label="Loading order" />
  if (order.isError) {
    return (
      <ResourceError
        notFound={getApiError(order.error)?.code === 'NOT_FOUND'}
        what="order"
        message={orderErrorMessage(order.error)}
        back={{ to: '/orders', label: 'Back to orders' }}
        onRetry={() => void order.refetch()}
        retrying={order.isFetching}
      />
    )
  }
  return <OrderDetail order={order.data} />
}

/** Which dialog is open. CONFIRM and PACK need none; COURIER = send to courier. */
type OpenDialog = 'SHIP' | 'DELIVER' | 'RETURN' | 'CANCEL' | 'COURIER' | null

function OrderDetail({ order }: { order: Order }) {
  const { can } = usePermissions()
  const action = useOrderAction(order.id)
  const shipments = useOrderShipments(order.id)
  const send = useSendShipment(order.id)
  const [dialog, setDialog] = useState<OpenDialog>(null)
  const [message, setMessage] = useState<{ tone: 'success' | 'error'; text: string } | null>(null)
  /** After a failed confirm: item index → "SKU: requested 3, available 1". */
  const [shortItems, setShortItems] = useState<Map<number, string>>(new Map())

  function run(input: OrderActionInput, done: string) {
    setMessage(null)
    setShortItems(new Map())
    action.mutate(input, {
      onSuccess: () => {
        setDialog(null)
        setMessage({ tone: 'success', text: done })
      },
      onError: (e) => {
        if (errorCodeOf(e) === 'INSUFFICIENT_STOCK') {
          setShortItems(shortItemsOf(e))
          setMessage({ tone: 'error', text: getApiError(e)?.message ?? 'Not enough stock to confirm this order.' })
        } else if (dialog === null) {
          setMessage({ tone: 'error', text: orderErrorMessage(e, 'Could not change the status.') })
        }
        // Errors of an open dialog are shown inside it (dialogError below).
      },
    })
  }

  function onAction(a: OrderAction) {
    if (a === 'CONFIRM') run({ action: 'CONFIRM' }, 'Order confirmed. Stock is reserved.')
    else if (a === 'PACK') run({ action: 'PACK' }, 'Order marked packed.')
    else {
      action.reset()
      setDialog(a)
    }
  }

  function onSend(body: SendShipmentRequest) {
    setMessage(null)
    send.mutate(body, {
      onSuccess: (shipment) => {
        setDialog(null)
        setMessage(
          shipment.status === 'BOOKING'
            ? { tone: 'success', text: 'The courier did not answer yet. SellerDesk will retry automatically.' }
            : {
                tone: 'success',
                text: `Booked with ${COURIER_LABELS[shipment.provider]}${shipment.trackingCode ? `, tracking ${shipment.trackingCode}` : ''}.`,
              },
        )
      },
    })
  }

  const dialogError = dialog && action.isError ? orderErrorMessage(action.error, 'Could not change the status.') : null
  const stockReserved = order.status === 'CONFIRMED' || order.status === 'PACKED'
  const busyAction = action.isPending ? action.variables?.action : undefined

  // While a courier booking is active, manual ship and cancel are refused (409 SHIPMENT_ACTIVE):
  // hide them. Sending needs a PACKED order, ORDER_FULFILL and no active booking; it is offered
  // only once the bookings are loaded, so we never offer it for an order that is already booked.
  const hasActiveShipment = shipments.data?.some((s) => isActiveShipment(s.status)) ?? false
  // Users who manage returns use "Create return" (Returns card) instead of the one-step
  // "Mark returned", so they never see two ways to do the same thing.
  const orderActions = order.allowedActions.filter(
    (a) => !(hasActiveShipment && (a === 'SHIP' || a === 'CANCEL')) && !(a === 'RETURN' && can('RETURN_MANAGE')),
  )
  const canSend = order.status === 'PACKED' && can('ORDER_FULFILL') && shipments.isSuccess && !hasActiveShipment
  const busy = action.isPending || send.isPending

  return (
    <div className="mx-auto max-w-6xl space-y-5">
      <PageHeader
        back={{ to: '/orders', label: 'Orders' }}
        title={<span className="tabular-nums">{order.orderNumber}</span>}
        meta={<OrderStatusBadge status={order.status} />}
        description={`${formatDateTime(order.createdAt)} · ${SOURCE_LABELS[order.source]} · by ${order.createdBy.name}`}
        className="mb-0"
        actions={
          (orderActions.length > 0 || canSend) && (
          <>
            {canSend && (
              <Button
                loading={send.isPending}
                disabled={action.isPending}
                onClick={() => {
                  send.reset()
                  setDialog('COURIER')
                }}
              >
                Send to courier
              </Button>
            )}
            {orderActions.map((a) => (
              <Button
                key={a}
                // With a courier at hand, marking shipped by hand is the fallback, not the main action.
                variant={a === 'CANCEL' || (canSend && a === 'SHIP') ? 'secondary' : 'primary'}
                className={a === 'CANCEL' ? 'text-danger' : undefined}
                loading={busyAction === a}
                disabled={busy && busyAction !== a}
                onClick={() => onAction(a)}
              >
                {ACTION_LABELS[a]}
              </Button>
            ))}
          </>
          )
        }
      />

      <OrderDocumentButtons orderId={order.id} />

      {message && (
        <Alert tone={message.tone}>
          {message.text}
          {shortItems.size > 0 && (
            <ul className="mt-1 list-disc pl-5">
              {[...shortItems.values()].map((text) => (
                <li key={text}>{text}</li>
              ))}
            </ul>
          )}
          {shortItems.size > 0 && can('STOCK_ADJUST') && (
            <p className="mt-1">
              <Link to="/inventory?stockStatus=LOW_OR_OUT" className="font-semibold underline">
                Restock in Inventory
              </Link>
            </p>
          )}
        </Alert>
      )}
      {order.status === 'CANCELLED' && order.cancelReason && <Alert tone="info">Cancelled: {order.cancelReason}</Alert>}
      {order.status === 'RETURNED' && order.returnReason && <Alert tone="info">Returned: {order.returnReason}</Alert>}

      <div className="grid gap-6 lg:grid-cols-[2fr_1fr]">
        <div className="space-y-6">
          <ItemsSection order={order} shortItems={shortItems} />
          <ShipmentPanel order={order} />
          {/* Rendered only once the bookings are known: a SHIPPED order with an active booking gets no "Create return". */}
          {shipments.isSuccess && <OrderReturnsPanel order={order} hasActiveShipment={hasActiveShipment} />}
          <OrderTimeline orderId={order.id} />
        </div>
        <div className="space-y-6">
          <CustomerSection order={order} linkToCustomer={can('CUSTOMER_VIEW')} />
          <MoneySection order={order} />
          {(order.shipping || order.note) && (
            <section className="space-y-2 rounded-lg border border-border bg-surface p-4 text-sm sm:p-5">
              {order.shipping && (
                <p className="text-fg">
                  <span className="font-medium text-fg">Courier: </span>
                  {[order.shipping.courierName, order.shipping.trackingId].filter(Boolean).join(' · ') || '—'}
                </p>
              )}
              {order.note && (
                <p className="text-fg">
                  <span className="font-medium text-fg">Note: </span>
                  {order.note}
                </p>
              )}
            </section>
          )}
        </div>
      </div>

      {dialog === 'CANCEL' && (
        <CancelDialog
          open
          title={`Cancel ${order.orderNumber}?`}
          stockNote={stockReserved}
          busy={action.isPending}
          error={dialogError}
          onConfirm={(reason) => run({ action: 'CANCEL', reason }, 'Order cancelled.')}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog === 'COURIER' && (
        <SendToCourierDialog
          open
          busy={send.isPending}
          error={send.isError ? shipmentErrorMessage(send.error, 'Could not send the order to the courier.') : null}
          errorDetails={rejectedFieldsOf(send.error)}
          onConfirm={onSend}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog === 'SHIP' && (
        <ShipDialog
          open
          busy={action.isPending}
          error={dialogError}
          onConfirm={(body) => run({ action: 'SHIP', body }, 'Order marked shipped.')}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog === 'RETURN' && (
        <ReturnDialog
          open
          items={order.items}
          busy={action.isPending}
          error={dialogError}
          onConfirm={(body) => run({ action: 'RETURN', body }, 'Order marked returned.')}
          onClose={() => setDialog(null)}
        />
      )}
      <ConfirmDialog
        open={dialog === 'DELIVER'}
        title="Mark delivered?"
        confirmLabel="Mark delivered"
        loading={action.isPending}
        onConfirm={() => run({ action: 'DELIVER' }, 'Order marked delivered.')}
        onCancel={() => setDialog(null)}
      >
        The courier delivered the parcel and collected {formatTaka(order.codAmount)}. This counts the order on the customer.
        {dialogError && <span className="mt-2 block text-danger">{dialogError}</span>}
      </ConfirmDialog>
    </div>
  )
}

function ItemsSection({ order, shortItems }: { order: Order; shortItems: Map<number, string> }) {
  return (
    <section className="rounded-lg border border-border bg-surface">
      <h2 className="border-b border-border px-4 py-3 font-semibold text-fg sm:px-5">Items</h2>
      <ul className="divide-y divide-border">
        {order.items.map((item, i) => {
          const short = shortItems.get(i)
          const lowNow = item.available !== undefined && item.available < item.quantity
          return (
            <li key={item.variantId} className={cn('flex gap-3 px-4 py-3 sm:px-5', short && 'bg-danger-soft')}>
              <div className="min-w-0 flex-1">
                <p className="truncate font-medium text-fg">{item.productName}</p>
                <p className="text-sm text-fg-muted">
                  {item.variantName} · <span className="font-mono text-xs">{item.sku}</span>
                </p>
                {short && <p className="text-sm text-danger">{short}</p>}
                {!short && lowNow && (
                  <p className="text-sm text-warning">Only {item.available} available now: confirming will fail until you restock.</p>
                )}
                {!short && !lowNow && item.available !== undefined && <p className="text-xs text-fg-muted">{item.available} available</p>}
                {item.returnedRestocked !== null && (
                  <p className="text-xs text-fg-muted">{item.returnedRestocked ? 'Returned to stock' : 'Not restocked (damaged)'}</p>
                )}
                {item.returnedRestocked === null && item.returnableQuantity < item.quantity && (
                  <p className="text-xs text-fg-muted">
                    {item.quantity - item.returnableQuantity} of {item.quantity} returned
                  </p>
                )}
              </div>
              <div className="text-right text-sm tabular-nums">
                <p className="text-fg-muted">
                  {item.quantity} × {formatTaka(item.unitPrice)}
                </p>
                <p className="font-medium text-fg">{formatTaka(item.lineTotal)}</p>
              </div>
            </li>
          )
        })}
      </ul>
    </section>
  )
}

function CustomerSection({ order, linkToCustomer }: { order: Order; linkToCustomer: boolean }) {
  const a = order.customer.address
  return (
    <section className="rounded-lg border border-border bg-surface p-4 text-sm sm:p-5">
      <div className="flex items-center justify-between gap-2">
        <h2 className="font-semibold text-fg">Customer</h2>
        {order.riskSnapshot && <RiskBadge level={order.riskSnapshot.level} score={order.riskSnapshot.score} />}
      </div>
      <p className="mt-2 font-medium text-fg">
        {linkToCustomer ? (
          <Link to={`/customers/${order.customer.id}`} className="hover:text-primary">
            {order.customer.name}
          </Link>
        ) : (
          order.customer.name
        )}
      </p>
      <a href={`tel:${order.customer.phone}`} className="tabular-nums text-fg hover:text-primary">
        {order.customer.phone}
      </a>
      <p className="mt-2 text-fg">{a.line}</p>
      <p className="text-fg">{[a.area, a.district].filter(Boolean).join(', ')}</p>
      {a.note && <p className="text-fg-muted">{a.note}</p>}
      <p className="mt-1 text-xs text-fg-muted">{ZONE_LABELS[a.zone]}</p>
    </section>
  )
}

function MoneySection({ order }: { order: Order }) {
  return (
    <section className="rounded-lg border border-border bg-surface p-4 text-sm sm:p-5">
      <h2 className="font-semibold text-fg">Payment</h2>
      <MoneyLines
        subtotal={order.subtotal}
        discount={order.discount}
        deliveryCharge={order.deliveryCharge}
        total={order.total}
        advancePaid={order.advancePaid}
        codAmount={order.codAmount}
      />
    </section>
  )
}
