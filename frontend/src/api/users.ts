import { api, unwrap } from './client'
import type { components } from './schema'

export type User = components['schemas']['User']
export type UserCreate = components['schemas']['UserCreate']
export type UserUpdate = components['schemas']['UserUpdate']
export type UserPage = components['schemas']['UserPage']
export type Site = components['schemas']['Site']

/** Users admin API (contract tag `users`, ADMIN only; the server enforces it). */
export const usersApi = {
  list: (page: number, size: number, sort?: string) =>
    unwrap(api.GET('/users', { params: { query: { page, size, sort } } })),
  create: (body: UserCreate) => unwrap(api.POST('/users', { body })),
  update: (userId: number, body: UserUpdate) =>
    unwrap(api.PUT('/users/{userId}', { params: { path: { userId } }, body })),
  resetPassword: (userId: number, temporaryPassword: string) =>
    unwrap(
      api.POST('/users/{userId}/reset-password', {
        params: { path: { userId } },
        body: { temporaryPassword },
      }),
    ),
}

/** Sites visible to the user (contract `listSites`); `active` omitted = active and inactive. */
export const sitesApi = {
  list: (active?: boolean) => unwrap(api.GET('/sites', { params: { query: { active } } })),
}
