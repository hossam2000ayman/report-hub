import { describe, expect, it } from 'vitest'
import {
  aggregationsFor,
  copyAsNew,
  formFromTemplate,
  keyFromHeader,
  newColumn,
  newKpi,
  toInput,
} from '@/composables/templateForm'
import type { Template } from '@/api/templates'

const CLIMATE: Template = {
  id: 1,
  nameEn: 'Climate',
  nameAr: 'المناخ',
  locked: true,
  siteIds: [1],
  columnCount: 1,
  kpiCount: 1,
  columns: [
    {
      id: 10,
      key: 'temperature_c',
      headerEn: 'Temperature (°C)',
      headerAr: 'الحرارة',
      type: 'NUMBER',
      required: true,
      unit: '°C',
      min: -30,
      max: 70,
    },
  ],
  kpis: [
    {
      id: 20,
      code: 'pct_hot',
      nameEn: 'Hot',
      nameAr: 'حار',
      aggregation: 'PCT_OUTSIDE',
      columnKey: 'temperature_c',
      rowLimitOp: 'GT',
      rowLimitValue: 30,
      unit: '%',
    },
  ],
}

describe('template editor logic (spec F3 §4)', () => {
  it.each([
    ['Temperature (°C)', 'temperature_c'],
    ['  Humidity %  ', 'humidity'],
    ['Café sales', 'cafe_sales'],
    ['2026 total', 'c_2026_total'],
    ['التاريخ', ''],
  ])('US04_keyFromHeader(%j) = %j', (header, key) => {
    expect(keyFromHeader(header)).toBe(key)
  })

  it('US04_onlyCountFitsNonNumberColumns', () => {
    expect(aggregationsFor('NUMBER')).toContain('AVG')
    expect(aggregationsFor('TEXT')).toEqual(['COUNT'])
    expect(aggregationsFor('DATE')).toEqual(['COUNT'])
  })

  it('US04_toInputLeavesOutEmptyOptionalValues', () => {
    const column = {
      ...newColumn(),
      key: 'notes',
      headerEn: 'Notes',
      headerAr: 'ملاحظات',
      type: 'TEXT' as const,
      min: 5,
    }
    const kpi = {
      ...newKpi('notes'),
      code: 'notes',
      aggregation: 'COUNT' as const,
      rowLimitValue: 3,
    }

    const input = toInput({ nameEn: 'N', nameAr: 'ن', columns: [column], kpis: [kpi], siteIds: [] })

    expect(input.columns[0]).not.toHaveProperty('uid')
    expect(input.columns[0]!.min).toBeUndefined() // min only for NUMBER
    expect(input.columns[0]!.unit).toBeUndefined()
    expect(input.kpis[0]!.rowLimitValue).toBeUndefined() // row limit only for PCT_OUTSIDE
  })

  it('US04_roundTripKeepsIds', () => {
    const input = toInput(formFromTemplate(CLIMATE))

    expect(input.columns[0]!.id).toBe(10)
    expect(input.kpis[0]).toMatchObject({ id: 20, rowLimitOp: 'GT', rowLimitValue: 30 })
  })

  it('BR11_copyAsNewDropsIdsAndMarksNames', () => {
    const input = toInput(copyAsNew(CLIMATE, { en: '(copy)', ar: '(نسخة)' }))

    expect(input.nameEn).toBe('Climate (copy)')
    expect(input.nameAr).toBe('المناخ (نسخة)')
    expect(input.columns[0]!.id).toBeUndefined()
    expect(input.kpis[0]!.id).toBeUndefined()
    expect(input.columns[0]!.key).toBe('temperature_c')
  })
})
