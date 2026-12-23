import type { Severity, SiteValue, ThresholdInput, TrendPoint } from '@/api/dashboard'
import { formatValue } from './numbers'

/**
 * ECharts options for the dashboard (spec F5 §4, ADR-006), built by pure functions so they can be
 * tested without a canvas. One KPI per chart (D-5), so one series: no legend, no categorical
 * palette. Time runs left to right in both languages (D-6). Bars use the reserved status colours,
 * always with the severity word in the tooltip (never colour alone).
 */
export const COLORS = {
  series: '#257de0',
  WARNING: '#fbb315',
  CRITICAL: '#dc3c3d',
  text: '#191919',
  secondary: '#666666',
  grid: '#e7e7e7',
  axis: '#c2c2c2',
} as const

export interface ChartLabels {
  warning: string
  critical: string
  severity: Record<Severity, string>
}

interface Common {
  unit: string | null | undefined
  threshold: ThresholdInput | null | undefined
  locale: string
  labels: ChartLabels
}

interface TooltipParam {
  dataIndex: number
}

const ENTITIES: Record<string, string> = {
  '&': '&amp;',
  '<': '&lt;',
  '>': '&gt;',
  '"': '&quot;',
  "'": '&#39;',
}

/** ECharts tooltips are HTML: names typed by users are escaped (threat model: script in values). */
function escape(text: string): string {
  return text.replace(/[&<>"']/g, (c) => ENTITIES[c]!)
}

/** Dashed reference lines that end in their name and number (dataviz mark spec). */
function thresholdLines(threshold: Common['threshold'], labels: ChartLabels, locale: string) {
  if (!threshold) {
    return undefined
  }
  const line = (value: number, name: string) => ({
    yAxis: value,
    label: { formatter: `${name} ${formatValue(value, null, locale)}`, color: COLORS.secondary },
  })
  return {
    silent: true,
    symbol: 'none',
    lineStyle: { type: 'dashed' as const, width: 1.5, color: COLORS.secondary },
    label: { position: 'insideEndTop' as const },
    data: [
      line(threshold.warningValue, labels.warning),
      line(threshold.criticalValue, labels.critical),
    ],
  }
}

/** Bars start at zero (their length is the value); a line may zoom to its range. */
function axes(categories: string[], unit: Common['unit'], fromZero: boolean) {
  return {
    grid: { left: 56, right: 24, top: 32, bottom: 32, containLabel: false },
    xAxis: {
      type: 'category' as const,
      data: categories,
      inverse: false, // D-6: the same picture in Arabic and English
      axisLine: { lineStyle: { color: COLORS.axis } },
      axisTick: { show: false },
      axisLabel: { color: COLORS.secondary, hideOverlap: true },
    },
    yAxis: {
      type: 'value' as const,
      position: 'left' as const,
      name: unit ?? '',
      nameTextStyle: { color: COLORS.secondary },
      scale: !fromZero,
      splitLine: { lineStyle: { color: COLORS.grid, type: 'solid' as const, width: 1 } },
      axisLabel: { color: COLORS.secondary },
    },
  }
}

export function trendOption(input: Common & { months: string[]; points: TrendPoint[] }) {
  const byMonth = new Map(input.points.map((p) => [p.month, p]))
  const data = input.months.map((month) => {
    const point = byMonth.get(month)
    return { value: point ? point.value : null, severity: point?.severity ?? null }
  })
  return {
    ...axes(input.months, input.unit, false),
    tooltip: {
      trigger: 'axis' as const,
      formatter: (params: TooltipParam[]) => {
        const i = params[0]?.dataIndex ?? 0
        const d = data[i]
        const value =
          d?.value == null
            ? '—'
            : `${formatValue(d.value, input.unit, input.locale)} · ${input.labels.severity[d.severity!]}`
        return `<b dir="ltr">${input.months[i]}</b><br/><span dir="ltr">${escape(value)}</span>`
      },
    },
    series: [
      {
        type: 'line' as const,
        data,
        connectNulls: false, // a month without data is a gap, not a zero
        symbol: 'circle',
        symbolSize: 8,
        lineStyle: { width: 2, color: COLORS.series },
        itemStyle: { color: COLORS.series },
        markLine: thresholdLines(input.threshold, input.labels, input.locale),
      },
    ],
  }
}

export function bySiteOption(
  input: Common & {
    bars: SiteValue[]
    siteName: (id: number) => string
    siteCode: (id: number) => string
  },
) {
  const data = input.bars.map((b) => ({
    value: b.value,
    severity: b.severity,
    siteId: b.siteId,
    itemStyle: {
      color: b.severity === 'OK' ? COLORS.series : COLORS[b.severity],
      borderRadius: [4, 4, 0, 0],
    },
  }))
  return {
    ...axes(
      input.bars.map((b) => input.siteCode(b.siteId)),
      input.unit,
      true,
    ),
    tooltip: {
      trigger: 'axis' as const,
      axisPointer: { type: 'shadow' as const },
      formatter: (params: TooltipParam[]) => {
        const d = data[params[0]?.dataIndex ?? 0]
        if (!d) return ''
        return (
          `<bdi>${escape(input.siteName(d.siteId))}</bdi><br/>` +
          `<span dir="ltr">${escape(formatValue(d.value, input.unit, input.locale))}</span>` +
          ` · ${escape(input.labels.severity[d.severity])}`
        )
      },
    },
    series: [
      {
        type: 'bar' as const,
        data,
        barMaxWidth: 24,
        markLine: thresholdLines(input.threshold, input.labels, input.locale),
      },
    ],
  }
}
