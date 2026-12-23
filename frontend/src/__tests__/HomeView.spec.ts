import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import HomeView from '@/views/HomeView.vue'
import { setLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { json, ME, mountWith, stubServer, testRouter } from './helpers'

async function home(path = '/', health: () => Response = () => json(200, { status: 'UP' })) {
  stubServer((_request, urlPath) => (urlPath === '/actuator/health' ? health() : json(200, ME)))
  const router = testRouter()
  await router.push(path)
  const result = mountWith(HomeView, router)
  await useAuthStore().refresh()
  await flushPromises()
  return result
}

describe('Home (signed in)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('T0_welcomesTheUserAndShowsBackendUp', async () => {
    const { wrapper } = await home()

    expect(wrapper.text()).toContain('Welcome, Sara')
    expect(wrapper.get('[data-test="health"]').text()).toBe('Backend: UP')
  })

  it('BR05_deniedPageShowsAMessage', async () => {
    const { wrapper } = await home('/?denied=1')

    expect(wrapper.get('[data-test="denied"]').text()).toBe("You don't have access to this.")
  })

  it('T0_showsUnreachableWhenBackendIsDown', async () => {
    const { wrapper } = await home('/', () => {
      throw new TypeError('Failed to fetch')
    })

    expect(wrapper.get('[data-test="health"]').text()).toBe('Backend: unreachable')
  })
})
