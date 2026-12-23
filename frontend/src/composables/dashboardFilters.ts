import type { LocationQuery, LocationQueryRaw } from 'vue-router'
import { addMonths, isMonth } from '@/utils/months'

/** The dashboard's filters; all of them live in the URL query (spec F5 §4). */
export interface DashboardFilters {
  templateId: number
  from: string
  to: string
  /** Empty = every site the user may see. */
  siteIds: number[]
  /** The KPI the two charts show; null = the template's first (D-5). */
  kpiId: number | null
}

export type PartialFilters = Partial<Omit<DashboardFilters, 'siteIds'>> & { siteIds: number[] }

export const LAST_TEMPLATE_KEY = 'reporthub.dashboard.templateId'

function single(value: LocationQuery[string] | undefined): string | undefined {
  const v = Array.isArray(value) ? value[0] : value
  return typeof v === 'string' && v !== '' ? v : undefined
}

function positiveId(value: string | undefined): number | undefined {
  if (value === undefined || !/^\d{1,15}$/.test(value)) {
    return undefined
  }
  const id = Number(value)
  return id > 0 ? id : undefined
}

/** What the URL says; values that don't parse are dropped, never guessed. */
export function parseFilters(query: LocationQuery): PartialFilters {
  const result: PartialFilters = { siteIds: [] }
  const templateId = positiveId(single(query.templateId))
  if (templateId !== undefined) result.templateId = templateId
  const from = single(query.from)
  if (isMonth(from)) result.from = from
  const to = single(query.to)
  if (isMonth(to)) result.to = to
  const kpi = positiveId(single(query.kpi))
  if (kpi !== undefined) result.kpiId = kpi
  const sites = single(query.siteIds)
  if (sites) {
    const ids = sites.split(',').map((s) => positiveId(s.trim()))
    if (ids.every((id) => id !== undefined)) {
      result.siteIds = [...new Set(ids as number[])].sort((a, b) => a - b)
    }
  }
  return result
}

export function toQuery(filters: DashboardFilters): LocationQueryRaw {
  const query: LocationQueryRaw = {
    templateId: String(filters.templateId),
    from: filters.from,
    to: filters.to,
  }
  if (filters.siteIds.length > 0) {
    query.siteIds = [...filters.siteIds].sort((a, b) => a - b).join(',')
  }
  if (filters.kpiId !== null) {
    query.kpi = String(filters.kpiId)
  }
  return query
}

/** The 12 months ending at the last complete month (BR-13). */
export function defaultPeriod(currentMonth: string): { from: string; to: string } {
  const to = addMonths(currentMonth, -1)
  return { from: addMonths(to, -11), to }
}

/**
 * Fills what the URL doesn't say: the last template used (if it still exists), else the first that
 * covers one of the user's sites (a non-admin sees only their sites in `siteIds`), else the first;
 * the default period unless the URL has a complete, ordered one. Null when there are no templates.
 */
export function resolveFilters(
  partial: PartialFilters,
  context: {
    templates: { id: number; siteIds?: number[] }[]
    lastTemplateId: number | null
    currentMonth: string
  },
): DashboardFilters | null {
  const exists = (id: number | null | undefined) =>
    id != null && context.templates.some((t) => t.id === id)
  const templateId = exists(partial.templateId)
    ? partial.templateId!
    : exists(context.lastTemplateId)
      ? context.lastTemplateId!
      : (context.templates.find((t) => (t.siteIds?.length ?? 0) > 0) ?? context.templates[0])?.id
  if (templateId === undefined) {
    return null
  }
  const period =
    partial.from && partial.to && partial.from <= partial.to
      ? { from: partial.from, to: partial.to }
      : defaultPeriod(context.currentMonth)
  return {
    templateId,
    ...period,
    siteIds: partial.siteIds,
    kpiId: templateId === partial.templateId ? (partial.kpiId ?? null) : null,
  }
}
