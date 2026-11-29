import { Link } from 'react-router'
import { formatTaka } from '../../../lib/money'
import { usePermissions } from '../../auth/usePermissions'
import { COURIER_LABELS } from '../../shipments/shipmentLabels'
import { useCodOutstanding } from '../queries'
import { ChartCard } from './ChartCard'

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
      height="h-32"
    >
      <p className="text-3xl font-semibold tabular-nums text-slate-900">{formatTaka(cod.data?.total)}</p>
      <ul className="mt-3 space-y-1 text-sm">
        {rows.map((c) => (
          <li key={c.provider} className="flex justify-between gap-2 border-t border-slate-100 pt-1">
            <span className="text-slate-700">
              {COURIER_LABELS[c.provider]}{' '}
              <span className="text-xs text-slate-500">
                {c.unsettledCount} unsettled, {c.openSettlementCount} open settlement{c.openSettlementCount === 1 ? '' : 's'}
              </span>
            </span>
            <span className="tabular-nums font-medium text-slate-900">{formatTaka(c.outstanding)}</span>
          </li>
        ))}
      </ul>
      {can('COD_VIEW') && (
        <Link to="/cod" className="mt-3 inline-block text-sm font-semibold text-indigo-600 hover:text-indigo-500">
          Go to COD →
        </Link>
      )}
    </ChartCard>
  )
}
