import { describe, expect, it } from 'vitest'
import {
  defaultPeriod,
  parseFilters,
  resolveFilters,
  toQuery,
} from '@/composables/dashboardFilters'
import { addMonths, monthIn, monthToDate, dateToMonth } from '@/utils/months'
import { formatNumber, formatValue } from '@/utils/numbers'

const TEMPLATES = [{ id: 10 }, { id: 20 }]

describe('dashboard filters in the URL (spec F5 §4)', () => {
  it('US10_filtersAreReadFromTheUrl', () => {
    expect(
      parseFilters({ templateId: '20', from: '2025-11', to: '2026-10', siteIds: '3,1', kpi: '7' }),
    ).toEqual({ templateId: 20, from: '2025-11', to: '2026-10', siteIds: [1, 3], kpiId: 7 })
  })

  it('US10_brokenUrlValuesAreIgnored', () => {
    expect(
      parseFilters({ templateId: 'x', from: '2026-13', to: '2026-1', siteIds: '1,a,-2', kpi: '' }),
    ).toEqual({ siteIds: [] })
  })

  it('US10_filtersAreWrittenToTheUrl', () => {
    expect(
      toQuery({ templateId: 10, from: '2025-11', to: '2026-10', siteIds: [2, 1], kpiId: null }),
    ).toEqual({ templateId: '10', from: '2025-11', to: '2026-10', siteIds: '1,2' })
    expect(
      toQuery({ templateId: 10, from: '2026-01', to: '2026-02', siteIds: [], kpiId: 4 }),
    ).toEqual({ templateId: '10', from: '2026-01', to: '2026-02', kpi: '4' })
  })

  it('US10_defaultsAre12MonthsToTheLastCompleteMonth', () => {
    expect(defaultPeriod('2026-11')).toEqual({ from: '2025-11', to: '2026-10' })
    expect(defaultPeriod('2026-01')).toEqual({ from: '2025-01', to: '2025-12' })
  })

  it('US10_defaultTemplateIsTheLastUsedElseTheFirst', () => {
    const base = { templates: TEMPLATES, currentMonth: '2026-11' }

    expect(resolveFilters({ siteIds: [] }, { ...base, lastTemplateId: 20 })).toMatchObject({
      templateId: 20,
      from: '2025-11',
      to: '2026-10',
    })
    expect(resolveFilters({ siteIds: [] }, { ...base, lastTemplateId: 99 })?.templateId).toBe(10)
    // a template that no longer exists in the URL falls back too
    expect(
      resolveFilters({ templateId: 55, siteIds: [] }, { ...base, lastTemplateId: null }),
    ).toMatchObject({ templateId: 10 })
    expect(resolveFilters({ siteIds: [] }, { ...base, templates: [], lastTemplateId: null })).toBe(
      null,
    )
  })

  it('US10_defaultTemplateHasOneOfTheUsersSites', () => {
    const templates = [
      { id: 10, siteIds: [] }, // the viewer has none of its sites
      { id: 20, siteIds: [3] },
    ]

    expect(
      resolveFilters({ siteIds: [] }, { templates, currentMonth: '2026-11', lastTemplateId: null })
        ?.templateId,
    ).toBe(20)
  })

  it('US10_urlPeriodIsKeptWhenValid', () => {
    const ctx = { templates: TEMPLATES, currentMonth: '2026-11', lastTemplateId: null }

    expect(resolveFilters({ from: '2026-01', to: '2026-03', siteIds: [] }, ctx)).toMatchObject({
      from: '2026-01',
      to: '2026-03',
    })
    // only one end, or in the wrong order: the default period
    expect(resolveFilters({ from: '2026-05', to: '2026-03', siteIds: [] }, ctx)).toMatchObject({
      from: '2025-11',
      to: '2026-10',
    })
  })
})

describe('months (BR-07)', () => {
  it('BR07_monthInTheCompanyTimeZone', () => {
    const lateOctoberUtc = new Date('2026-10-31T23:30:00Z')

    expect(monthIn(lateOctoberUtc, 'Africa/Cairo')).toBe('2026-11')
    expect(monthIn(lateOctoberUtc, 'UTC')).toBe('2026-10')
  })

  it('BR07_monthArithmetic', () => {
    expect(addMonths('2026-01', -1)).toBe('2025-12')
    expect(addMonths('2025-11', 14)).toBe('2027-01')
    expect(dateToMonth(monthToDate('2026-03'))).toBe('2026-03')
  })
})

describe('numbers (spec F5 D-7)', () => {
  it('D7_latinDigitsInBothLanguages', () => {
    expect(formatNumber(12345.678, 'ar')).toBe('12,345.68')
    expect(formatNumber(12345.678, 'en')).toBe('12,345.68')
    expect(formatNumber(22.5, 'ar')).toBe('22.5')
    expect(formatNumber(20, 'en')).toBe('20')
  })

  it('US09_valueWithUnit', () => {
    expect(formatValue(22.5, '°C', 'en')).toBe('22.5 °C')
    expect(formatValue(8.4, '%', 'ar')).toBe('8.4 %')
    expect(formatValue(1200, undefined, 'en')).toBe('1,200')
  })
})
