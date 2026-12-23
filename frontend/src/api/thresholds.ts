import { api, unwrap } from './client'
import type { components } from './schema'

export type KpiThreshold = components['schemas']['KpiThreshold']
export type ThresholdSaved = components['schemas']['ThresholdSaved']
export type ThresholdInput = components['schemas']['ThresholdInput']

/** Thresholds (contract tag `thresholds`): everyone reads, admins set and remove. */
export const thresholdsApi = {
  list: (templateId: number) =>
    unwrap(api.GET('/thresholds', { params: { query: { templateId } } })),
  set: (kpiId: number, body: ThresholdInput) =>
    unwrap(api.PUT('/thresholds/{kpiId}', { params: { path: { kpiId } }, body })),
  remove: (kpiId: number) =>
    unwrap(api.DELETE('/thresholds/{kpiId}', { params: { path: { kpiId } } })),
}
