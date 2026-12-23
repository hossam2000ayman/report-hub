import { api } from './client'
import type { components } from './schema'

export type DemoInfo = components['schemas']['DemoInfo']

let cached: Promise<DemoInfo | null> | null = null

/**
 * The public demo's accounts (H3, NFR-06), or null when this isn't the demo (the endpoint is 404
 * in prod). Asked once per page load: it never changes while the app runs.
 */
export function demoInfo(): Promise<DemoInfo | null> {
  cached ??= api
    .GET('/demo')
    .then(({ data, response }) =>
      response.ok && data && Array.isArray(data.accounts) && typeof data.password === 'string'
        ? data
        : null,
    )
    .catch(() => null)
  return cached
}

/** For tests. */
export function forgetDemoInfo(): void {
  cached = null
}
