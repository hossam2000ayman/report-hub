import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import ReportsView from '@/views/ReportsView.vue'
import { setLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { fileNameFrom } from '@/utils/download'
import { json, ME, mountWith, problem, SITES, stubServer, testRouter } from './helpers'

const TEMPLATES = [
  {
    id: 10,
    nameEn: 'Climate',
    nameAr: 'المناخ',
    locked: true,
    columnCount: 3,
    kpiCount: 2,
    siteIds: [1, 2],
  },
]

function pdfAnswer() {
  // a string body: jsdom's Response would turn a Blob into the text "[object Blob]"
  return new Response('%PDF-1.7', {
    status: 200,
    headers: {
      'Content-Type': 'application/pdf',
      'Content-Disposition': 'attachment; filename="report-climate-2026-01-2026-03-en.pdf"',
    },
  })
}

async function open(path = '/', answer: () => Response | Promise<Response> = pdfAnswer) {
  const calls = stubServer((request, p) => {
    if (p === '/api/me') return json(200, ME)
    if (p === '/api/templates') return json(200, TEMPLATES)
    if (p === '/api/sites') return json(200, SITES)
    if (p === '/api/company')
      return json(200, { nameEn: 'Acme', nameAr: 'أكمي', timezone: 'Africa/Cairo', hasLogo: false })
    if (p === '/api/reports' && request.method === 'POST') return answer()
    return json(404, {})
  })
  const router = testRouter()
  await router.push(path)
  const result = mountWith(ReportsView, router)
  await useAuthStore().refresh()
  await flushPromises()
  await flushPromises()
  return { ...result, calls }
}

describe('Reports S-07 (spec F6 §4)', () => {
  let saved: { name: string; size: number }[]
  beforeEach(() => {
    setLocale('en')
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-11-05T10:00:00Z'))
    saved = []
    // the browser download itself: record the name and size instead
    // the browser download itself: record the name and size instead (jsdom has no blob URLs)
    URL.createObjectURL = (blob: Blob) => {
      saved.push({ name: '', size: blob.size })
      return 'blob:test'
    }
    URL.revokeObjectURL = () => {}
    HTMLAnchorElement.prototype.click = function (this: HTMLAnchorElement) {
      saved[saved.length - 1]!.name = this.download
    }
  })
  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('US12_downloadNameComesFromContentDisposition', () => {
    expect(fileNameFrom('attachment; filename="report-climate-2025-11-2026-10-ar.pdf"')).toBe(
      'report-climate-2025-11-2026-10-ar.pdf',
    )
    expect(fileNameFrom("attachment; filename*=UTF-8''r%C3%A9port.pdf")).toBe('réport.pdf')
    expect(fileNameFrom(null)).toBe('report.pdf')
    expect(fileNameFrom('attachment; filename="../../etc/x.pdf"')).toBe('x.pdf') // no paths
  })

  it('US12_preFilledFromTheDashboardQuery', async () => {
    const { wrapper, calls } = await open('/?templateId=10&from=2026-01&to=2026-03&siteIds=2')
    await wrapper.get('[data-test="generate"]').trigger('click')
    await flushPromises()

    const post = calls.find((c) => c.method === 'POST')!
    expect(await post.clone().json()).toEqual({
      templateId: 10,
      from: '2026-01',
      to: '2026-03',
      siteIds: [2],
      lang: 'en',
    })
    expect(post.headers.get('X-XSRF-TOKEN')).toBeNull() // no cookie in the test; sent when present
    expect(saved).toEqual([{ name: 'report-climate-2026-01-2026-03-en.pdf', size: 8 }])
    expect(wrapper.get('[data-test="done"]').text()).toBe('Your report was downloaded.')
  })

  it('US12_defaultsAndUiLanguage', async () => {
    setLocale('ar')
    const { wrapper, calls } = await open()
    await wrapper.get('[data-test="generate"]').trigger('click')
    await flushPromises()

    const body = await calls
      .find((c) => c.method === 'POST')!
      .clone()
      .json()
    expect(body).toMatchObject({ templateId: 10, from: '2025-11', to: '2026-10', lang: 'ar' })
    expect(body.siteIds).toBeUndefined() // all visible sites
  })

  it('US12_buttonDisabledWhileGenerating', async () => {
    let finish: (r: Response) => void = () => {}
    const { wrapper } = await open(
      '/',
      () => new Promise<Response>((resolve) => (finish = resolve)),
    )
    await wrapper.get('[data-test="generate"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-test="generate"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="preparing"]').text()).toBe('Preparing your report…')

    finish(pdfAnswer())
    await flushPromises()
    expect(wrapper.get('[data-test="generate"]').attributes('disabled')).toBeUndefined()
  })

  it('D2_reportInProgressMessage', async () => {
    const { wrapper } = await open('/', () => problem(429, 'REPORT_IN_PROGRESS'))
    await wrapper.get('[data-test="generate"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-test="error"]').text()).toBe(
      'A report is already being prepared. Try again in a few seconds.',
    )
    expect(saved).toHaveLength(0)
  })
})
