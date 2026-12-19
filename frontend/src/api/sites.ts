import { api, unwrap } from './client'
import type { components } from './schema'

export type Site = components['schemas']['Site']
export type SiteInput = components['schemas']['SiteInput']
export type Company = components['schemas']['Company']
export type CompanyUpdate = components['schemas']['CompanyUpdate']

/** Sites (contract tag `sites`): everyone lists their visible sites, admins create and edit. */
export const sitesAdminApi = {
  list: () => unwrap(api.GET('/sites')),
  create: (body: SiteInput) => unwrap(api.POST('/sites', { body })),
  update: (siteId: number, body: SiteInput) =>
    unwrap(api.PUT('/sites/{siteId}', { params: { path: { siteId } }, body })),
}

/** Company settings (contract tag `company`). */
export const companyApi = {
  get: () => unwrap(api.GET('/company')),
  update: (body: CompanyUpdate) => unwrap(api.PUT('/company', { body })),
  /** multipart/form-data with one `file` part; the browser sets the boundary. */
  uploadLogo: (file: File) =>
    unwrap(
      api.PUT('/company/logo', {
        body: { file: file as unknown as string },
        bodySerializer: (body) => {
          const form = new FormData()
          form.append('file', body.file as unknown as Blob)
          return form
        },
      }),
    ),
  /** Same-origin URL; `version` changes after an upload so the browser fetches the new image. */
  logoUrl: (version: number) => `/api/company/logo?v=${version}`,
}
