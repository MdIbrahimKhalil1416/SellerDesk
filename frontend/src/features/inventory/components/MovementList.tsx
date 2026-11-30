import { cn } from '../../../lib/cn'
import type { Movement } from '../../../types/inventory'
import { formatDateTime, MOVEMENT_LABELS, REASON_LABELS, signed } from '../labels'
import { Table, TBody, Td, Th, THead, Tr } from '../../../components/ui/Table'

/** What a movement did, in one short line: "Damaged · water damage", "Order SD-1042", the note... */
function details(m: Movement): string | null {
  const parts: string[] = []
  if (m.reasonCode) parts.push(REASON_LABELS[m.reasonCode].replace(' (explain in the note)', ''))
  if (m.orderNumber) parts.push(`Order ${m.orderNumber}`)
  if (m.note) parts.push(m.note)
  return parts.length > 0 ? parts.join(' · ') : null
}

function Delta({ value }: { value: number }) {
  return <span className={cn('font-medium tabular-nums', value > 0 ? 'text-success' : value < 0 ? 'text-danger' : 'text-fg-subtle')}>{signed(value)}</span>
}

/** Movement history: a table on desktop, cards on phones. Newest first (as the backend sends it). */
export function MovementList({ movements }: { movements: Movement[] }) {
  return (
    <>
      <div className="hidden overflow-x-auto rounded-lg border border-border bg-surface md:block">
        <Table>
          <THead>
            <tr>
              <Th>When</Th>
              <Th>Type</Th>
              <Th numeric>On hand</Th>
              <Th numeric>Reserved</Th>
              <Th numeric>Available after</Th>
              <Th>Details</Th>
              <Th>By</Th>
            </tr>
          </THead>
          <TBody>
            {movements.map((m) => (
              <Tr key={m.id}>
                <Td className="whitespace-nowrap text-fg-muted">{formatDateTime(m.createdAt)}</Td>
                <Td className="whitespace-nowrap text-fg">{MOVEMENT_LABELS[m.type]}</Td>
                <Td numeric>
                  <Delta value={m.onHandDelta} />
                  <span className="block text-xs text-fg-subtle">→ {m.onHandAfter}</span>
                </Td>
                <Td numeric>
                  <Delta value={m.reservedDelta} />
                  <span className="block text-xs text-fg-subtle">→ {m.reservedAfter}</span>
                </Td>
                <Td numeric className="text-fg">{m.availableAfter}</Td>
                <Td className="max-w-xs text-fg-muted">{details(m) ?? <span className="text-fg-subtle">—</span>}</Td>
                <Td className="whitespace-nowrap text-fg-muted">{m.createdBy.name}</Td>
              </Tr>
            ))}
          </TBody>
        </Table>
      </div>

      <ul className="space-y-2 md:hidden">
        {movements.map((m) => (
          <li key={m.id} className="rounded-lg border border-border bg-surface p-3 text-sm">
            <div className="flex items-start justify-between gap-2">
              <p className="font-medium text-fg">{MOVEMENT_LABELS[m.type]}</p>
              <p className="text-right text-xs text-fg-muted">{formatDateTime(m.createdAt)}</p>
            </div>
            <p className="mt-1 text-fg-muted">
              On hand <Delta value={m.onHandDelta} /> → {m.onHandAfter} · Reserved <Delta value={m.reservedDelta} /> → {m.reservedAfter}
            </p>
            <p className="text-fg-muted">
              Available after: <span className="font-medium text-fg">{m.availableAfter}</span>
            </p>
            {details(m) && <p className="mt-1 text-fg-muted">{details(m)}</p>}
            <p className="mt-1 text-xs text-fg-subtle">By {m.createdBy.name}</p>
          </li>
        ))}
      </ul>
    </>
  )
}
