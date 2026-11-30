import { Bar, BarChart, CartesianGrid, LabelList, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'
import { ChartCard, ChartTable } from '../../../components/ui/ChartCard'
import { tooltipStyle, useChartColors } from '../../../lib/chartColors'
import { formatTaka } from '../../../lib/money'
import type { DateRange } from '../../../types/analytics'
import { compactTaka } from '../../analytics/analyticsRange'
import { EXPENSE_CATEGORY_LABELS } from '../../expenses/expenseLabels'
import { profitErrorMessage } from '../profitLabels'
import { useExpensesByCategory } from '../queries'

/**
 * One series (expense amount), one category per bar, so a single hue is enough: the category is
 * the axis label and every bar carries its amount as text, so color never has to tell anything
 * apart. Series 1 passes the contrast and lightness checks against the surface in both themes.
 * Largest first; empty categories stay (a zero is information).
 */
export function ExpensesByCategoryChart({ range }: { range: DateRange }) {
  const query = useExpensesByCategory(range)
  const c = useChartColors()
  const data = query.data
  const rows = (data?.categories ?? [])
    .map((cat) => ({ name: EXPENSE_CATEGORY_LABELS[cat.category], total: cat.total, count: cat.count }))
    .sort((a, b) => b.total - a.total)
  const axis = { fill: c.axis, fontSize: 12 }

  return (
    <ChartCard
      title="Expenses by category"
      description={data ? `${formatTaka(data.total)} in ${data.count} expense${data.count === 1 ? '' : 's'}; archived ones not counted.` : undefined}
      query={query}
      isEmpty={!!data && data.count === 0}
      emptyText="No expenses recorded in this date range."
      errorText={(e) => profitErrorMessage(e)}
    >
      <div className="h-64" aria-hidden="true">
        <ResponsiveContainer width="100%" height="100%">
          <BarChart data={rows} layout="vertical" margin={{ top: 4, right: 64, bottom: 4, left: 4 }} barCategoryGap={6}>
            <CartesianGrid stroke={c.grid} horizontal={false} />
            <XAxis type="number" tickFormatter={compactTaka} tick={axis} allowDecimals={false} axisLine={{ stroke: c.grid }} />
            <YAxis type="category" dataKey="name" tick={axis} width={84} tickLine={false} axisLine={false} />
            <Tooltip
              formatter={(value, _name, item) => [`${formatTaka(Number(value))} (${String((item.payload as { count: number }).count)})`, 'Spent']}
              {...tooltipStyle(c)}
            />
            <Bar dataKey="total" name="Spent" fill={c.series1} radius={[0, 4, 4, 0]} maxBarSize={20}>
              <LabelList dataKey="total" position="right" fill={c.label} fontSize={12} formatter={(v) => compactTaka(Number(v))} />
            </Bar>
          </BarChart>
        </ResponsiveContainer>
      </div>
      <ChartTable caption="Expenses by category" headers={['Category', 'Amount', 'Expenses']} rows={rows.map((r) => [r.name, formatTaka(r.total), r.count])} />
    </ChartCard>
  )
}
