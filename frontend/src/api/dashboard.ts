import { api, unwrap } from './client'
import type { components } from './schema'

export type Dashboard = components['schemas']['Dashboard']
export type KpiCard = components['schemas']['KpiCard']
export type TrendPoint = components['schemas']['TrendPoint']
export type SiteValue = components['schemas']['SiteValue']
export type DashboardAlert = components['schemas']['Alert']
export type Severity = components['schemas']['Severity']
export type ThresholdInput = components['schemas']['ThresholdInput']

export interface DashboardQuery {
  templateId: number
  from: string
  to: string
  /** Empty = all sites the user may see (BR-05 is checked by the server). */
  siteIds: number[]
}

/** Dashboard (contract tag `dashboard`). */
export const dashboardApi = {
  get: (query: DashboardQuery) =>
    unwrap(
      api.GET('/dashboard', {
        params: {
          query: {
            templateId: query.templateId,
            from: query.from,
            to: query.to,
            ...(query.siteIds.length > 0 ? { siteIds: query.siteIds } : {}),
          },
        },
      }),
    ),
}
