import { StatusPill, type PillTone } from '../../../components/ui/StatusPill'
import type { StockStatus } from '../../../types/inventory'

const STYLES: Record<StockStatus, { label: string; tone: PillTone }> = {
  IN_STOCK: { label: 'In stock', tone: 'success' },
  LOW: { label: 'Low stock', tone: 'warning' },
  OUT: { label: 'Out of stock', tone: 'danger' },
}

/** In stock / Low stock / Out of stock. Status is computed by the backend from `available` and the threshold. */
export function StockStatusBadge({ status }: { status: StockStatus }) {
  const style = STYLES[status]
  return <StatusPill tone={style.tone}>{style.label}</StatusPill>
}

/** Grey chip for variants that cannot be ordered any more (inactive variant or archived product). */
export function InactiveBadge({ archived }: { archived: boolean }) {
  return <StatusPill>{archived ? 'Archived' : 'Inactive'}</StatusPill>
}
