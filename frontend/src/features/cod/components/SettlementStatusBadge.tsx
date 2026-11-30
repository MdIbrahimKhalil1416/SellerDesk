import { cn } from '../../../lib/cn'
import { formatSignedTaka } from '../../../lib/money'
import type { SettlementStatus } from '../../../types/cod'
import { DIFFERENCE_STYLES, differenceTone, SETTLEMENT_STATUS_LABELS, SETTLEMENT_STATUS_TONES } from '../codLabels'
import { StatusPill } from '../../../components/ui/StatusPill'

export function SettlementStatusBadge({ status, className }: { status: SettlementStatus; className?: string }) {
  return (
    <StatusPill tone={SETTLEMENT_STATUS_TONES[status]} className={className}>
      {SETTLEMENT_STATUS_LABELS[status]}
    </StatusPill>
  )
}

/** received − expected, coloured: red when the courier paid less, green when exact, amber when more. */
export function DifferenceAmount({ difference, className }: { difference: number; className?: string }) {
  const tone = differenceTone(difference)
  return (
    <span className={cn('tabular-nums font-medium', DIFFERENCE_STYLES[tone], className)}>
      {formatSignedTaka(difference)}
      <span className="sr-only">{tone === 'short' ? ' short' : tone === 'over' ? ' over' : ' exact'}</span>
    </span>
  )
}
