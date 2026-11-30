import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import { formatTaka } from '../../../lib/money'
import { COURIER_LABELS } from '../../shipments/shipmentLabels'
import { codErrorMessage } from '../codErrors'
import { useOutstanding } from '../queries'
import { Skeleton } from '../../../components/ui/Skeleton'

/**
 * One card per courier: how much COD it still owes, split into shipments not in any settlement
 * yet and what open settlements still lack.
 */
export function OutstandingCards() {
  const summary = useOutstanding()

  if (summary.isPending) {
    return (
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3" role="status" aria-label="Loading outstanding COD">
        {Array.from({ length: 2 }, (_, i) => (
          <Skeleton key={i} className="h-28 rounded-lg" />
        ))}
      </div>
    )
  }
  if (summary.isError) {
    return (
      <Alert tone="error">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span>{codErrorMessage(summary.error, 'Could not load the outstanding COD.')}</span>
          <Button variant="secondary" onClick={() => void summary.refetch()}>
            Try again
          </Button>
        </div>
      </Alert>
    )
  }
  if (summary.data.length === 0) {
    return (
      <p className="rounded-lg border border-dashed border-border-strong bg-surface p-4 text-sm text-fg-muted">
        Nothing outstanding: no courier owes you COD right now.
      </p>
    )
  }
  return (
    <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
      {summary.data.map((o) => (
        <section key={o.provider} className="rounded-lg border border-border bg-surface p-4">
          <h2 className="text-sm font-medium text-fg-muted">{COURIER_LABELS[o.provider]} owes</h2>
          <p className="mt-1 text-2xl font-semibold tabular-nums text-fg">{formatTaka(o.outstanding)}</p>
          <dl className="mt-2 space-y-0.5 text-xs text-fg-muted">
            <div className="flex justify-between gap-2">
              <dt>
                {o.unsettledCount} unsettled shipment{o.unsettledCount === 1 ? '' : 's'}
              </dt>
              <dd className="tabular-nums">{formatTaka(o.unsettledExpected)}</dd>
            </div>
            <div className="flex justify-between gap-2">
              <dt>
                {o.openSettlementCount} open settlement{o.openSettlementCount === 1 ? '' : 's'}
              </dt>
              <dd className="tabular-nums">{formatTaka(o.openSettlementShortfall)}</dd>
            </div>
          </dl>
        </section>
      ))}
    </div>
  )
}
