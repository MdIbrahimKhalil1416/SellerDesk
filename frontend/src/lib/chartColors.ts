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

function read(name: string, fallback: string): string {
  const value = getComputedStyle(document.documentElement).getPropertyValue(name).trim()
  return value || fallback
}

export function useChartColors(): ChartColors {
  const { theme } = useTheme()
  return useMemo(() => {
    void theme // recompute when the theme changes
    return {
      series1: read('--sd-chart-1', '#2a5fe6'),
      series2: read('--sd-chart-2', '#d9621f'),
      series3: read('--sd-chart-3', '#008f72'),
      grid: read('--sd-border', '#e3e7ed'),
      axis: read('--sd-fg-subtle', '#6b7280'),
      label: read('--sd-fg-muted', '#4b5563'),
      surface: read('--sd-surface', '#ffffff'),
      border: read('--sd-border', '#e3e7ed'),
      fg: read('--sd-fg', '#111827'),
      cursor: read('--sd-surface-sunken', '#f1f3f6'),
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
