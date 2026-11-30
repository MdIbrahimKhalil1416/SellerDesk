import { StatusPill, type PillTone } from '../../../components/ui/StatusPill'
import type { StaffRowStatus } from '../../../types/staff'
import { STATUS_LABELS } from '../staffLabels'

const tones: Record<StaffRowStatus, PillTone> = {
  ACTIVE: 'success',
  DISABLED: 'neutral',
  INVITED: 'info',
  EXPIRED: 'warning',
}

export function StaffStatusBadge({ status }: { status: StaffRowStatus }) {
  return <StatusPill tone={tones[status]}>{STATUS_LABELS[status]}</StatusPill>
}
