import { useState } from 'react'
import { useSearchParams } from 'react-router'
import { DateRangePicker } from '../../components/ui/DateRangePicker'
import { PageHeader } from '../../components/ui/PageHeader'
import type { DateRange, Granularity } from '../../types/analytics'
import { daysIn, defaultGranularity, MAX_DAILY_DAYS, type Preset, rangeFromParams, rangeLabel } from './analyticsRange'
import { CourierChart, FunnelChart, ReturnReasonsChart, TopProductsChart } from './components/BreakdownCharts'
import { CodOutstandingCard } from './components/CodOutstandingCard'
import { KpiCards } from './components/KpiCards'
import { SalesChart } from './components/SalesChart'

/**
 * /analytics (ANALYTICS_VIEW): headline numbers, sales over time and breakdowns for one date
 * range (docs/modules/ANALYTICS.md). The range lives in the URL (?range=7d, or
 * ?range=custom&from=..&to=..) so a link shows the same numbers. Days are Dhaka days. Numbers may
 * be up to 2 minutes old (server cache).
 */
export function AnalyticsPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const { preset, range } = rangeFromParams(searchParams)
  const [chosen, setChosen] = useState<Granularity | null>(null)
  // A chosen "day" no longer fits a long range: fall back to weeks there.
  const granularity = chosen && !(chosen === 'DAY' && daysIn(range) > MAX_DAILY_DAYS) ? chosen : defaultGranularity(range)

  function setRange(next: Preset, custom?: DateRange) {
    setSearchParams(next === 'custom' && custom ? { range: 'custom', from: custom.from, to: custom.to } : { range: next }, { replace: true })
  }

  return (
    <div className="space-y-5">
      <PageHeader
        title="Analytics"
        description={`${rangeLabel(range)} · Bangladesh time · may be up to 2 minutes behind`}
        actions={
          <DateRangePicker
            key={`${range.from}:${range.to}`}
            preset={preset}
            range={range}
            onPreset={(p) => setRange(p)}
            onCustom={(r) => setRange('custom', r)}
          />
        }
        className="mb-0"
      />

      <KpiCards range={range} />

      <SalesChart range={range} granularity={granularity} onGranularity={setChosen} />

      <div className="grid gap-5 lg:grid-cols-2">
        <TopProductsChart range={range} />
        <FunnelChart range={range} />
        <ReturnReasonsChart range={range} />
        <CourierChart range={range} />
      </div>

      <CodOutstandingCard />
    </div>
  )
}
