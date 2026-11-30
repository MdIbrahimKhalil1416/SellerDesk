import { StatusPill } from '../../../components/ui/StatusPill'
import type { OrderStatus } from '../../../types/order'
import { STATUS_LABELS, STATUS_TONES } from '../orderLabels'

export function OrderStatusBadge({ status, className }: { status: OrderStatus; className?: string }) {
  return (
    <StatusPill tone={STATUS_TONES[status]} className={className}>
      {STATUS_LABELS[status]}
    </StatusPill>
  )
}
