import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import AppShell from '@/components/AppShell.vue'
import { setLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { json, ME, mountWith, stubServer, testRouter } from './helpers'

async function shellFor(me: typeof ME) {
  stubServer((_request, path) =>
    path === '/api/auth/logout' ? new Response(null, { status: 204 }) : json(200, me),
  )
  const router = testRouter()
  await router.push('/')
  const result = mountWith(AppShell, router)
  await useAuthStore().refresh()
  await flushPromises()
  return result
}

describe('App shell (spec F1 §4)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('F1_showsWhoIsSignedInAndTheirRole', async () => {
    const { wrapper } = await shellFor(ME)

    expect(wrapper.get('[data-test="signed-in-as"]').text()).toContain('Sara')
    expect(wrapper.get('[data-test="signed-in-as"]').text()).toContain('Uploader')
  })

  it('NFR03_arabicSwitchFlipsDirectionAndLabels', async () => {
    const { wrapper } = await shellFor(ME)

    await wrapper.get('[data-test="language-switch"]').trigger('click')

    expect(document.documentElement.dir).toBe('rtl')
    expect(document.documentElement.lang).toBe('ar')
    expect(wrapper.get('[data-test="signed-in-as"]').text()).toContain('رافع ملفات')
  })

  it('US02_signOutForgetsTheUserAndGoesToSignIn', async () => {
    const { wrapper, router } = await shellFor(ME)

    await wrapper.get('[data-test="sign-out"]').trigger('click')
    await flushPromises()

    expect(useAuthStore().isSignedIn).toBe(false)
    expect(router.currentRoute.value.name).toBe('sign-in')
  })

  it('NFR06_demoNoticeOnlyOnTheDemo', async () => {
    const plain = await shellFor(ME) // any other answer than the demo info: no notice
    expect(plain.wrapper.find('[data-test="demo-notice"]').exists()).toBe(false)
    vi.unstubAllGlobals()
    const { forgetDemoInfo } = await import('@/api/demo')
    forgetDemoInfo()

    stubServer((_request, path) =>
      path === '/api/demo'
        ? json(200, { accounts: [], password: 'p', resetsAt: '03:00', timezone: 'Africa/Cairo' })
        : json(200, ME),
    )
    const router = testRouter()
    await router.push('/')
    const { wrapper } = mountWith(AppShell, router)
    await useAuthStore().refresh()
    await flushPromises()

    expect(wrapper.get('[data-test="demo-notice"]').text()).toContain(
      'Demo: data resets every night at 03:00',
    )
  })
})
