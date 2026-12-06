import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import HomeView from '@/views/HomeView.vue'
import { i18n, setLocale } from '@/i18n'

function mountHome() {
  return mount(HomeView, { global: { plugins: [i18n] } })
}

describe('HomeView (T0 walking skeleton)', () => {
  beforeEach(() => {
    setLocale('en')
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => new Response(JSON.stringify({ status: 'UP' }))),
    )
  })

  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('T0_showsTitleAndBackendUp', async () => {
    const wrapper = mountHome()
    await flushPromises()

    expect(wrapper.text()).toContain('ReportHub')
    expect(wrapper.get('[data-test="health"]').text()).toBe('Backend: UP')
  })

  it('T0_switchingToArabicSetsRtl', async () => {
    const wrapper = mountHome()
    await flushPromises()

    await wrapper.get('button').trigger('click')

    expect(document.documentElement.dir).toBe('rtl')
    expect(document.documentElement.lang).toBe('ar')
    expect(wrapper.get('[data-test="health"]').text()).toBe('الخادم: يعمل')
  })

  it('T0_showsUnreachableWhenBackendIsDown', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => {
        throw new TypeError('Failed to fetch')
      }),
    )
    const wrapper = mountHome()
    await flushPromises()

    expect(wrapper.get('[data-test="health"]').text()).toBe('Backend: unreachable')
  })
})
