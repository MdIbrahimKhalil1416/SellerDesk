import { Link, useSearchParams } from 'react-router'
import { DateRangePicker } from '../../components/ui/DateRangePicker'
import { PageHeader } from '../../components/ui/PageHeader'
import type { DateRange } from '../../types/analytics'
import { PROFIT_PRESETS, type Preset, rangeFromParams, rangeLabel, dhakaToday } from '../analytics/analyticsRange'
import { usePermissions } from '../auth/usePermissions'
import { ExpensesByCategoryChart } from './components/ExpensesByCategoryChart'
import { MissingDataNotice } from './components/MissingDataNotice'
import { ProductMarginTable } from './components/ProductMarginTable'
import { ProfitBreakdown, ProfitSummaryCards } from './components/ProfitSummaryCards'
import { useProfitSummary } from './queries'

/**
 * /profit (PROFIT_VIEW): what the shop really earned in a date range (docs/modules/PROFIT.md).
 * The range lives in the URL (?range=month, or ?range=custom&from=..&to=..). Days are Bangladesh
 * days. Order and return changes may take up to 2 minutes to show; a new expense shows at once.
 */
export function ProfitPage() {
  const { can } = usePermissions()
  const [searchParams, setSearchParams] = useSearchParams()
  const { preset, range } = rangeFromParams(searchParams, dhakaToday(), PROFIT_PRESETS)
  const summary = useProfitSummary(range)

  function setRange(next: Preset, custom?: DateRange) {
    setSearchParams(next === 'custom' && custom ? { range: 'custom', from: custom.from, to: custom.to } : { range: next }, { replace: true })
  }

  return (
    <div className="space-y-5">
      <PageHeader
        title="Profit"
        description={
          <>
            {rangeLabel(range)} · Bangladesh time{summary.data?.partial ? ' · today is not finished yet' : ''}
            {(can('EXPENSE_MANAGE') || can('PROFIT_VIEW')) && (
              <>
                {' · '}
                <Link to="/expenses" className="font-medium text-primary hover:underline">
                  {can('EXPENSE_MANAGE') ? 'Record or edit expenses' : 'See all expenses'}
                </Link>
              </>
            )}
          </>
        }
        actions={
          <DateRangePicker
            key={`${range.from}:${range.to}`}
            presets={PROFIT_PRESETS}
            preset={preset}
            range={range}
            onPreset={(p) => setRange(p)}
            onCustom={(r) => setRange('custom', r)}
          />
        }
        className="mb-0"
      />

      <ProfitSummaryCards summary={summary} />

      {summary.data && <MissingDataNotice key={`${range.from}:${range.to}`} summary={summary.data} range={range} />}

      <div className="grid gap-5 lg:grid-cols-2">
        <ProfitBreakdown summary={summary} />
        <ExpensesByCategoryChart range={range} />
      </div>

      <ProductMarginTable range={range} />
    </div>
  )
}
