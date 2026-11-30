import { useMemo } from 'react'
import { useTheme } from './theme'

/**
 * Chart colors resolved from the design tokens (docs/UI.md §4.1, §9). SVG fill/stroke attributes
 * cannot read CSS variables reliably, so the values are read once per theme and passed as props.
 * Series colors follow a fixed order: series1 (blue), series2 (orange), series3 (aqua).
 */
export interface ChartColors {
  series1: string
  series2: string
  series3: string
  grid: string
  axis: string
  label: string
  surface: string
  border: string
  fg: string
  cursor: string
}

function read(name: string): string {
  return getComputedStyle(document.documentElement).getPropertyValue(name).trim()
}

export function useChartColors(): ChartColors {
  const { theme } = useTheme()
  return useMemo(() => {
    void theme // recompute when the theme changes
    return {
      series1: read('--sd-chart-1'),
      series2: read('--sd-chart-2'),
      series3: read('--sd-chart-3'),
      grid: read('--sd-border'),
      axis: read('--sd-fg-subtle'),
      label: read('--sd-fg-muted'),
      surface: read('--sd-surface'),
      border: read('--sd-border'),
      fg: read('--sd-fg'),
      cursor: read('--sd-surface-sunken'),
    }
  }, [theme])
}

/** Recharts tooltip styled like the app's overlays. */
export function tooltipStyle(c: ChartColors) {
  return {
    contentStyle: { background: c.surface, border: `1px solid ${c.border}`, borderRadius: 8, fontSize: 13, color: c.fg, boxShadow: 'var(--sd-shadow-overlay)' },
    labelStyle: { color: c.fg, fontWeight: 500 },
    itemStyle: { color: c.fg },
    cursor: { fill: c.cursor },
  }
}
