import type {
  Aggregation,
  ColumnType,
  CompareOp,
  KpiDefinition,
  Template,
  TemplateColumn,
  TemplateInput,
} from '@/api/templates'

/** A column row in the editor: the contract fields plus UI-only state. */
export interface ColumnRow {
  uid: number // stable v-for key, never sent
  id?: number
  key: string
  keyTouched: boolean // once the admin edits the key, it no longer follows the English header
  headerEn: string
  headerAr: string
  type: ColumnType
  required: boolean
  unit: string
  min: number | null
  max: number | null
}

export interface KpiRow {
  uid: number
  id?: number
  code: string
  nameEn: string
  nameAr: string
  aggregation: Aggregation
  columnKey: string
  rowLimitOp: CompareOp | null
  rowLimitValue: number | null
  unit: string
}

export interface TemplateForm {
  nameEn: string
  nameAr: string
  columns: ColumnRow[]
  kpis: KpiRow[]
  siteIds: number[]
}

export const ALL_AGGREGATIONS: Aggregation[] = ['AVG', 'MIN', 'MAX', 'SUM', 'COUNT', 'PCT_OUTSIDE']
export const OPERATORS: CompareOp[] = ['GT', 'GTE', 'LT', 'LTE']
export const OPERATOR_SYMBOL: Record<CompareOp, string> = { GT: '>', GTE: '≥', LT: '<', LTE: '≤' }

let nextUid = 1
const uid = () => nextUid++

/**
 * "Temperature (°C)" → "temperature_c": the server's key rule (lower-case letters, digits and _,
 * starting with a letter, at most 40). Only a suggestion; the server validates.
 */
export function keyFromHeader(header: string): string {
  let key = header
    .normalize('NFKD')
    .replace(/[\u0300-\u036f]/g, '') // drop accents
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
  if (key && !/^[a-z]/.test(key)) {
    key = `c_${key}`
  }
  return key.slice(0, 40).replace(/_+$/, '')
}

/** Spec F3 §4: only calculations that fit the column's type are offered (COUNT fits any). */
export function aggregationsFor(type: ColumnType | undefined): Aggregation[] {
  return type === 'NUMBER' ? ALL_AGGREGATIONS : ['COUNT']
}

export function newColumn(): ColumnRow {
  return {
    uid: uid(),
    key: '',
    keyTouched: false,
    headerEn: '',
    headerAr: '',
    type: 'NUMBER',
    required: true,
    unit: '',
    min: null,
    max: null,
  }
}

export function newKpi(columnKey = ''): KpiRow {
  return {
    uid: uid(),
    code: '',
    nameEn: '',
    nameAr: '',
    aggregation: 'AVG',
    columnKey,
    rowLimitOp: null,
    rowLimitValue: null,
    unit: '',
  }
}

export function emptyForm(): TemplateForm {
  return { nameEn: '', nameAr: '', columns: [newColumn()], kpis: [], siteIds: [] }
}

export function formFromTemplate(template: Template): TemplateForm {
  return {
    nameEn: template.nameEn,
    nameAr: template.nameAr,
    columns: template.columns.map((c) => ({
      uid: uid(),
      id: c.id,
      key: c.key,
      keyTouched: true, // saved keys never change by themselves
      headerEn: c.headerEn,
      headerAr: c.headerAr,
      type: c.type,
      required: c.required,
      unit: c.unit ?? '',
      min: c.min ?? null,
      max: c.max ?? null,
    })),
    kpis: template.kpis.map((k) => ({
      uid: uid(),
      id: k.id,
      code: k.code,
      nameEn: k.nameEn,
      nameAr: k.nameAr,
      aggregation: k.aggregation,
      columnKey: k.columnKey,
      rowLimitOp: k.rowLimitOp ?? null,
      rowLimitValue: k.rowLimitValue ?? null,
      unit: k.unit ?? '',
    })),
    siteIds: [...template.siteIds],
  }
}

/** "Copy as new template" (BR-11 way out): same definition, no ids, marked names. */
export function copyAsNew(template: Template, suffix: { en: string; ar: string }): TemplateForm {
  const form = formFromTemplate(template)
  form.nameEn = `${template.nameEn} ${suffix.en}`.slice(0, 120)
  form.nameAr = `${template.nameAr} ${suffix.ar}`.slice(0, 120)
  form.columns.forEach((c) => delete c.id)
  form.kpis.forEach((k) => delete k.id)
  return form
}

const blankToUndefined = (value: string) => (value.trim() === '' ? undefined : value)

/** The contract's TemplateInput: UI-only fields dropped, empty optional values left out. */
export function toInput(form: TemplateForm): TemplateInput {
  const columns: TemplateColumn[] = form.columns.map((c) => ({
    id: c.id,
    key: c.key,
    headerEn: c.headerEn,
    headerAr: c.headerAr,
    type: c.type,
    required: c.required,
    unit: blankToUndefined(c.unit),
    min: c.type === 'NUMBER' && c.min !== null ? c.min : undefined,
    max: c.type === 'NUMBER' && c.max !== null ? c.max : undefined,
  }))
  const kpis: KpiDefinition[] = form.kpis.map((k) => ({
    id: k.id,
    code: k.code,
    nameEn: k.nameEn,
    nameAr: k.nameAr,
    aggregation: k.aggregation,
    columnKey: k.columnKey,
    rowLimitOp: k.aggregation === 'PCT_OUTSIDE' ? (k.rowLimitOp ?? undefined) : undefined,
    rowLimitValue:
      k.aggregation === 'PCT_OUTSIDE' && k.rowLimitValue !== null ? k.rowLimitValue : undefined,
    unit: blankToUndefined(k.unit),
  }))
  return { nameEn: form.nameEn, nameAr: form.nameAr, columns, kpis, siteIds: form.siteIds }
}
