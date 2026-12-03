import { StatusPill, type PillTone } from './StatusPill'

export type RiskLevel = 'LOW' | 'MEDIUM' | 'HIGH'

const LEVEL_TONES: Record<RiskLevel, PillTone> = {
  LOW: 'success',
  MEDIUM: 'warning',
  HIGH: 'danger',
}

const LEVEL_LABELS: Record<RiskLevel, string> = {
  LOW: 'Low risk',
  MEDIUM: 'Medium risk',
  HIGH: 'High risk',
}

/**
 * Shared customer risk indicator built on {@link StatusPill} (docs/modules/RISK.md §11).
 */
export function RiskBadge({ level, score, className }: { level: RiskLevel; score?: number; className?: string }) {
  const label = score !== undefined ? `${LEVEL_LABELS[level]} · ${score}` : LEVEL_LABELS[level]
  return (
    <StatusPill tone={LEVEL_TONES[level]} className={className}>
      {label}
    </StatusPill>
  )
}
