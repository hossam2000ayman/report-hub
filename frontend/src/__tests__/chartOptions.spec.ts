import { describe, expect, it } from 'vitest'
import { bySiteOption, COLORS, trendOption, type ChartLabels } from '@/utils/chartOptions'

const LABELS: ChartLabels = {
  warning: 'Warning',
  critical: 'Critical',
  severity: { OK: 'OK', WARNING: 'Warning', CRITICAL: 'Critical' },
}
const THRESHOLD = { direction: 'ABOVE' as const, warningValue: 25, criticalValue: 30 }

describe('trend chart (US-10)', () => {
  const option = trendOption({
    months: ['2026-08', '2026-09', '2026-10'],
    points: [
      { kpiId: 5, month: '2026-08', value: 27.5, severity: 'WARNING' },
      { kpiId: 5, month: '2026-10', value: 22.456, severity: 'OK' },
    ],
    unit: '°C',
    threshold: THRESHOLD,
    locale: 'ar',
    labels: LABELS,
  })

  it('US10_onePointPerMonthWithGapsForMissingMonths', () => {
    expect(option.xAxis.data).toEqual(['2026-08', '2026-09', '2026-10'])
    expect(option.series[0]!.data.map((d) => d.value)).toEqual([27.5, null, 22.456])
    expect(option.series[0]!.connectNulls).toBe(false)
  })

  it('D6_timeRunsLeftToRightAlsoInArabic', () => {
    expect(option.xAxis.inverse).toBe(false)
    expect(option.yAxis.position).toBe('left')
  })

  it('US13_thresholdLinesWithNameAndNumber', () => {
    const lines = option.series[0]!.markLine!.data
    expect(lines.map((l) => l.yAxis)).toEqual([25, 30])
    expect(lines.map((l) => l.label.formatter)).toEqual(['Warning 25', 'Critical 30'])
    expect(option.series[0]!.markLine!.lineStyle.type).toBe('dashed')
  })

  it('US10_tooltipGivesValueUnitAndSeverityText', () => {
    const text = option.tooltip.formatter([{ dataIndex: 0 }])
    expect(text).toContain('2026-08')
    expect(text).toContain('27.5 °C')
    expect(text).toContain('Warning')
    expect(option.tooltip.formatter([{ dataIndex: 1 }])).toContain('—') // no data that month
  })

  it('US10_noThresholdNoLines', () => {
    const plain = trendOption({
      months: ['2026-10'],
      points: [],
      unit: null,
      threshold: null,
      locale: 'en',
      labels: LABELS,
    })
    expect(plain.series[0]!.markLine).toBeUndefined()
  })
})

describe('site comparison chart (US-10)', () => {
  const option = bySiteOption({
    bars: [
      { kpiId: 5, siteId: 1, value: 21, severity: 'OK' },
      { kpiId: 5, siteId: 2, value: 31.25, severity: 'CRITICAL' },
    ],
    siteName: (id) => (id === 1 ? 'WH-01 · مستودع مدينة نصر الكبير جداً' : 'WH-02 · Obour'),
    siteCode: (id) => `WH-0${id}`,
    unit: '°C',
    threshold: THRESHOLD,
    locale: 'en',
    labels: LABELS,
  })

  it('US10_oneBarPerSiteColouredBySeverity', () => {
    expect(option.xAxis.data).toEqual(['WH-01', 'WH-02']) // short codes on the axis
    expect(option.series[0]!.data.map((d) => d.value)).toEqual([21, 31.25])
    expect(option.series[0]!.data[1]!.itemStyle.color).toBe(COLORS.CRITICAL)
    expect(option.series[0]!.data[0]!.itemStyle.color).toBe(COLORS.series)
    expect(option.series[0]!.barMaxWidth).toBeLessThanOrEqual(24)
  })

  it('US10_tooltipHasTheFullSiteName', () => {
    const text = option.tooltip.formatter([{ dataIndex: 0 }])
    expect(text).toContain('مستودع مدينة نصر الكبير جداً')
    expect(text).toContain('21 °C')
    expect(option.tooltip.formatter([{ dataIndex: 1 }])).toContain('Critical')
  })

  it('D6_samePictureInBothLanguages', () => {
    expect(option.xAxis.inverse).toBe(false)
  })

  it('US10_barsStartAtZeroLinesMayZoom', () => {
    expect(option.yAxis.scale).toBe(false)
    expect(
      trendOption({
        months: [],
        points: [],
        unit: null,
        threshold: null,
        locale: 'en',
        labels: LABELS,
      }).yAxis.scale,
    ).toBe(true)
  })

  it('US10_namesAreEscapedInTooltips', () => {
    const hostile = bySiteOption({
      bars: [{ kpiId: 5, siteId: 1, value: 1, severity: 'OK' }],
      siteName: () => '<img src=x onerror=alert(1)>',
      siteCode: () => 'X',
      unit: null,
      threshold: null,
      locale: 'en',
      labels: LABELS,
    })
    expect(hostile.tooltip.formatter([{ dataIndex: 0 }])).toContain('&lt;img')
  })
})
