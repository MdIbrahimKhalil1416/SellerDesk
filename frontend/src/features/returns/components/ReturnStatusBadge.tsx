import { StatusPill } from '../../../components/ui/StatusPill'
import type { ReturnStatus } from '../../../types/return'
import { RETURN_STATUS_LABELS, RETURN_STATUS_TONES } from '../returnLabels'

export function ReturnStatusBadge({ status, className }: { status: ReturnStatus; className?: string }) {
  return (
    <StatusPill tone={RETURN_STATUS_TONES[status]} className={className}>
      {RETURN_STATUS_LABELS[status]}
    </StatusPill>
  )
}
