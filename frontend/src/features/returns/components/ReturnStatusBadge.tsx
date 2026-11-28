import { cn } from '../../../lib/cn'
import type { ReturnStatus } from '../../../types/return'
import { RETURN_STATUS_LABELS, RETURN_STATUS_STYLES } from '../returnLabels'

export function ReturnStatusBadge({ status, className }: { status: ReturnStatus; className?: string }) {
  return (
    <span className={cn('inline-flex items-center rounded-full px-2 py-0.5 text-xs font-medium ring-1', RETURN_STATUS_STYLES[status], className)}>
      {RETURN_STATUS_LABELS[status]}
    </span>
  )
}
