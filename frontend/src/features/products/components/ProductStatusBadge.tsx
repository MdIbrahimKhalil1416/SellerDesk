import { StatusPill } from '../../../components/ui/StatusPill'
import type { ProductStatus } from '../../../types/product'

export function ProductStatusBadge({ status }: { status: ProductStatus }) {
  return <StatusPill tone={status === 'ACTIVE' ? 'success' : 'neutral'}>{status === 'ACTIVE' ? 'Active' : 'Archived'}</StatusPill>
}
