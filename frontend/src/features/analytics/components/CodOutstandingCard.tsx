import { Link } from 'react-router'
import { ArrowRightIcon } from '../../../components/icons'
import { ChartCard } from '../../../components/ui/ChartCard'
import { formatTaka } from '../../../lib/money'
import { usePermissions } from '../../auth/usePermissions'
import { COURIER_LABELS } from '../../shipments/shipmentLabels'
import { analyticsErrorMessage } from '../analyticsRange'
import { useCodOutstanding } from '../queries'

/** What couriers owe right now (not range-based): same numbers as the COD page. */
export function CodOutstandingCard() {
  const cod = useCodOutstanding()
  const { can } = usePermissions()
  const rows = cod.data?.couriers.filter((c) => c.outstanding !== 0) ?? []

  return (
    <ChartCard
      title="Outstanding COD"
      description="What couriers owe you now, whatever the date range."
      query={cod}
      isEmpty={rows.length === 0}
      emptyText="Nothing outstanding: no courier owes you COD right now."
      errorText={analyticsErrorMessage}
      height="h-32"
    >
      <p className="text-2xl font-semibold tabular-nums tracking-tight text-fg">{formatTaka(cod.data?.total)}</p>
      <ul className="mt-3 divide-y divide-border text-sm">
        {rows.map((c) => (
          <li key={c.provider} className="flex justify-between gap-2 py-2">
            <span className="text-fg">
              {COURIER_LABELS[c.provider]}{' '}
              <span className="text-xs text-fg-subtle">
                {c.unsettledCount} unsettled, {c.openSettlementCount} open settlement{c.openSettlementCount === 1 ? '' : 's'}
              </span>
            </span>
            <span className="font-medium tabular-nums text-fg">{formatTaka(c.outstanding)}</span>
          </li>
        ))}
      </ul>
      {can('COD_VIEW') && (
        <Link to="/cod" className="mt-2 inline-flex items-center gap-1 text-[13px] font-medium text-primary hover:underline">
          Go to COD <ArrowRightIcon size={14} />
        </Link>
      )}
    </ChartCard>
  )
}
