import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import TemplatesView from '@/views/TemplatesView.vue'
import { setLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { ADMIN_ME, json, ME, mountWith, stubServer, testRouter } from './helpers'

const TEMPLATES = [
  {
    id: 1,
    nameEn: 'Climate',
    nameAr: 'المناخ',
    locked: true,
    siteIds: [1, 2],
    columnCount: 3,
    kpiCount: 2,
  },
  {
    id: 2,
    nameEn: 'Branch sales',
    nameAr: 'مبيعات الفروع',
    locked: false,
    siteIds: [],
    columnCount: 4,
    kpiCount: 3,
  },
]

async function templatesPage(me: object) {
  stubServer((_request, path) => (path === '/api/me' ? json(200, me) : json(200, TEMPLATES)))
  const router = testRouter()
  await router.push('/')
  const result = mountWith(TemplatesView, router)
  await useAuthStore().refresh()
  await flushPromises()
  return result.wrapper
}

describe('S-04 templates list (spec F3 §4)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('US04_listsTemplatesWithCountsAndLockedTag', async () => {
    const wrapper = await templatesPage(ADMIN_ME)

    expect(wrapper.findAll('[data-test="name"]').map((n) => n.text())).toEqual([
      'Climate',
      'Branch sales',
    ])
    expect(wrapper.findAll('[data-test="locked"]')).toHaveLength(1)
    expect(wrapper.get('[data-test="table"]').text()).toContain('3')
  })

  it('US05_downloadLinksInBothLanguages', async () => {
    const wrapper = await templatesPage(ME)

    expect(wrapper.get('[data-test="download-en"]').attributes('href')).toBe(
      '/api/templates/1/excel-template?lang=en',
    )
    expect(wrapper.get('[data-test="download-ar"]').attributes('href')).toBe(
      '/api/templates/1/excel-template?lang=ar',
    )
  })

  it('BR05_onlyAdminsSeeCreateAndEdit', async () => {
    const uploader = await templatesPage(ME)
    expect(uploader.find('[data-test="create"]').exists()).toBe(false)
    expect(uploader.find('[data-test="edit"]').exists()).toBe(false)

    const admin = await templatesPage(ADMIN_ME)
    expect(admin.find('[data-test="create"]').exists()).toBe(true)
    expect(admin.findAll('[data-test="edit"]')).toHaveLength(2)
  })

  it('NFR03_arabicNames', async () => {
    setLocale('ar')
    const wrapper = await templatesPage(ME)

    expect(wrapper.get('[data-test="name"]').text()).toBe('المناخ')
  })
})
