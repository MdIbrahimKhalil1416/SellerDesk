import { StatusPill } from '../../../components/ui/StatusPill'
import type { ShipmentStatus } from '../../../types/shipment'
import { SHIPMENT_STATUS_LABELS, SHIPMENT_STATUS_TONES } from '../shipmentLabels'

export function ShipmentStatusBadge({ status, className }: { status: ShipmentStatus; className?: string }) {
  return (
    <StatusPill tone={SHIPMENT_STATUS_TONES[status]} className={className}>
      {SHIPMENT_STATUS_LABELS[status]}
    </StatusPill>
  )
}

/** Small warning chips for a list row or card. */
export function ShipmentFlags({ codMismatch, needsManualCheck }: { codMismatch: boolean; needsManualCheck: boolean }) {
  if (!codMismatch && !needsManualCheck) return null
  return (
    <span className="inline-flex flex-wrap gap-1">
      {codMismatch && <StatusPill tone="warning">COD mismatch</StatusPill>}
      {needsManualCheck && <StatusPill tone="warning">Check courier panel</StatusPill>}
    </span>
  )
}
