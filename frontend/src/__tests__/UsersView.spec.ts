import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import UsersView from '@/views/UsersView.vue'
import { setLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import {
  ADMIN_ME,
  json,
  mountWith,
  problem,
  SITES,
  stubServer,
  testRouter,
  userRow,
} from './helpers'

function page(items: unknown[], totalItems = items.length) {
  return json(200, { items, page: 0, size: 20, totalItems })
}

async function usersPage(handler: (path: string, request: Request) => Response) {
  const calls = stubServer((request, path) => handler(path, request))
  const router = testRouter()
  await router.push('/users')
  const result = mountWith(UsersView, router)
  await useAuthStore().refresh()
  await flushPromises()
  return { ...result, calls }
}

function standard(path: string): Response {
  if (path === '/api/me') return json(200, ADMIN_ME)
  if (path === '/api/sites') return json(200, SITES)
  return page([
    userRow(),
    userRow({ id: 8, email: 'boss@acme.test', displayName: 'Boss', role: 'ADMIN', siteIds: [] }),
  ])
}

describe('S-06 users (spec F1 §4)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('US16_listsUsersWithRoleSitesAndStatus', async () => {
    const { wrapper, calls } = await usersPage(standard)

    const text = wrapper.get('[data-test="table"]').text()
    expect(text).toContain('Omar')
    expect(text).toContain('Uploader')
    expect(text).toContain('All sites') // admins see all (BR-05)
    expect(wrapper.get('[data-test="site-codes"]').text()).toBe('2 · WH-01, WH-02')
    const list = calls.find((request) => new URL(request.url).pathname === '/api/users')!
    expect(new URL(list.url).search).toBe('?page=0&size=20&sort=displayName%2Casc')
  })

  it('US16_emptyState', async () => {
    const { wrapper } = await usersPage((path) =>
      path === '/api/users' ? page([]) : standard(path),
    )

    expect(wrapper.get('[data-test="empty"]').text()).toBe('No users yet.')
  })

  it('US16_errorIsShownTranslated', async () => {
    const { wrapper } = await usersPage((path) =>
      path === '/api/users' ? problem(500, 'INTERNAL_ERROR') : standard(path),
    )

    expect(wrapper.get('[data-test="error"]').text()).toBe(
      'Something went wrong. Please try again.',
    )
  })

  it('D6_adminCantResetTheirOwnPassword', async () => {
    const { wrapper } = await usersPage((path) =>
      path === '/api/users'
        ? page([userRow({ id: 100, displayName: 'Boss', role: 'ADMIN' })])
        : standard(path),
    )

    expect(wrapper.get('[data-test="reset"]').attributes('disabled')).toBeDefined()
  })

  it('NFR03_arabicLabels', async () => {
    setLocale('ar')
    const { wrapper } = await usersPage(standard)

    expect(wrapper.text()).toContain('المستخدمون')
    expect(wrapper.get('[data-test="table"]').text()).toContain('رافع ملفات')
  })
})
