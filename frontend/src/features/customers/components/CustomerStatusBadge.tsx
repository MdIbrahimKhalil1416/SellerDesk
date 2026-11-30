import { StatusPill } from '../../../components/ui/StatusPill'
import type { CustomerStatus } from '../../../types/customer'

/** Shown only for archived customers; active is the normal case. */
export function CustomerStatusBadge({ status }: { status: CustomerStatus }) {
  if (status === 'ACTIVE') return null
  return <StatusPill>Archived</StatusPill>
}

/** Customer tags: plain labels (no status meaning, so no dot). */
export function TagChips({ tags }: { tags: string[] }) {
  if (tags.length === 0) return null
  return (
    <span className="flex flex-wrap gap-1">
      {tags.map((t) => (
        <StatusPill key={t} tone="info" dot={false}>
          {t}
        </StatusPill>
      ))}
    </span>
  )
}
