import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

// jsdom has no canvas: the chart itself is ECharts' job; its options are tested in chartOptions.spec
vi.mock('vue-echarts', () => ({
  default: { name: 'VChart', props: ['option'], template: '<div data-test="vchart" />' },
}))
import { flushPromises } from '@vue/test-utils'
import DashboardView from '@/views/DashboardView.vue'
import { setLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { LAST_TEMPLATE_KEY } from '@/composables/dashboardFilters'
import { ADMIN_ME, json, ME, mountWith, problem, SITES, stubServer, testRouter } from './helpers'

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
  {
    id: 20,
    nameEn: 'Sales',
    nameAr: 'المبيعات',
    locked: true,
    columnCount: 3,
    kpiCount: 1,
    siteIds: [2],
  },
]

function dashboard(overrides: Record<string, unknown> = {}) {
  return {
    kpis: [
      {
        kpiId: 5,
        kpiCode: 'avg_temp',
        nameEn: 'Avg temperature',
        nameAr: 'متوسط الحرارة',
        unit: '°C',
        value: 12345.5,
        severity: 'WARNING',
        threshold: { direction: 'ABOVE', warningValue: 25, criticalValue: 30 },
      },
      {
        kpiId: 6,
        kpiCode: 'pct_hot',
        nameEn: '% hot',
        nameAr: 'نسبة الحر',
        unit: '%',
        value: null,
        severity: 'OK',
        threshold: null,
      },
    ],
    trend: [
      { kpiId: 5, month: '2026-09', value: 24.1, severity: 'OK' },
      { kpiId: 6, month: '2026-09', value: 3, severity: 'OK' },
    ],
    bySite: [{ kpiId: 5, siteId: 1, value: 24.1, severity: 'OK' }],
    alerts: [
      {
        kpiId: 5,
        kpiCode: 'avg_temp',
        siteId: 2,
        month: '2026-10',
        value: 31.2,
        severity: 'CRITICAL',
      },
    ],
    totalAlerts: 512,
    missing: { month: '2026-10', siteIds: [1] },
    ...overrides,
  }
}

async function open(
  options: {
    path?: string
    me?: object
    sites?: object[]
    answer?: () => Response
    templates?: object[]
  } = {},
) {
  const calls = stubServer((_request, path) => {
    if (path === '/api/me') return json(200, options.me ?? ME)
    if (path === '/api/templates') return json(200, options.templates ?? TEMPLATES)
    if (path === '/api/sites') return json(200, options.sites ?? SITES)
    if (path === '/api/company')
      return json(200, { nameEn: 'Acme', nameAr: 'أكمي', timezone: 'Africa/Cairo', hasLogo: false })
    if (path === '/api/dashboard') return (options.answer ?? (() => json(200, dashboard())))()
    return json(404, {})
  })
  const router = testRouter()
  await router.push(options.path ?? '/')
  const result = mountWith(DashboardView, router)
  await useAuthStore().refresh()
  await flushPromises()
  await flushPromises()
  return { ...result, calls }
}

const dashboardCalls = (calls: Request[]) =>
  calls.filter((c) => new URL(c.url).pathname === '/api/dashboard').map((c) => new URL(c.url))

describe('Dashboard S-02 (spec F5 §4)', () => {
  beforeEach(() => {
    setLocale('en')
    localStorage.clear()
    vi.useFakeTimers({ toFake: ['Date'] })
    vi.setSystemTime(new Date('2026-11-05T10:00:00Z'))
  })
  afterEach(() => {
    vi.useRealTimers()
    vi.unstubAllGlobals()
  })

  it('US10_defaultsGoIntoTheUrlAndTheRequest', async () => {
    const { router, calls } = await open()

    expect(router.currentRoute.value.query).toEqual({
      templateId: '10',
      from: '2025-11',
      to: '2026-10',
    })
    const sent = dashboardCalls(calls)
    expect(sent).toHaveLength(1)
    expect(sent[0]!.searchParams.get('templateId')).toBe('10')
    expect(sent[0]!.searchParams.get('from')).toBe('2025-11')
    expect(sent[0]!.searchParams.has('siteIds')).toBe(false) // all visible sites
  })

  it('US10_urlFiltersAreUsed', async () => {
    localStorage.setItem(LAST_TEMPLATE_KEY, '20')
    const { calls } = await open({ path: '/?templateId=10&from=2026-01&to=2026-03&siteIds=2' })

    const sent = dashboardCalls(calls)[0]!
    expect(sent.searchParams.get('templateId')).toBe('10') // the URL wins over local storage
    expect(sent.searchParams.get('to')).toBe('2026-03')
    expect(sent.searchParams.get('siteIds')).toBe('2')
  })

  it('US10_lastTemplateUsedIsTheDefault', async () => {
    localStorage.setItem(LAST_TEMPLATE_KEY, '20')
    const { router } = await open()

    expect(router.currentRoute.value.query.templateId).toBe('20')
  })

  it('US09_cardsShowValueUnitSeverityTextAndNoData', async () => {
    const { wrapper } = await open()

    const cards = wrapper.findAll('[data-test="card"]')
    expect(cards).toHaveLength(2)
    expect(cards[0]!.get('[data-test="card-value"]').text()).toBe('12,345.5 °C')
    expect(cards[0]!.get('[data-test="card-value"]').attributes('dir')).toBe('ltr')
    // severity is text + icon, not colour alone
    const tag = cards[0]!.get('[data-test="severity"]')
    expect(tag.text()).toBe('Warning')
    expect(tag.find('.pi-exclamation-triangle').exists()).toBe(true)
    expect(cards[1]!.get('[data-test="card-value"]').text()).toBe('No data')
    expect(cards[1]!.find('[data-test="severity"]').exists()).toBe(false) // OK: no badge
  })

  it('D7_arabicKeepsLatinDigits', async () => {
    setLocale('ar')
    const { wrapper } = await open()

    expect(wrapper.get('[data-test="card-value"]').text()).toBe('12,345.5 °C')
    expect(wrapper.text()).toContain('متوسط الحرارة')
    expect(wrapper.get('[data-test="severity"]').text()).toBe('تحذير')
  })

  it('US14_alertsPanelSaysWhenCapped', async () => {
    const { wrapper } = await open()

    expect(wrapper.get('[data-test="alerts-capped"]').text()).toBe('Showing 1 of 512')
    const alert = wrapper.get('[data-test="alert"]')
    expect(alert.text()).toContain('WH-02 · Warehouse 02')
    expect(alert.text()).toContain('Avg temperature')
    expect(alert.text()).toContain('31.2 °C')
    expect(alert.text()).toContain('Critical')
  })

  it('US11_missingPanelListsSites', async () => {
    const { wrapper } = await open()

    expect(wrapper.get('[data-test="missing"]').text()).toContain('Missing uploads (2026-10)')
    expect(wrapper.get('[data-test="missing-sites"]').text()).toContain('WH-01 · Warehouse 01')
  })

  it('US11_allUploadedAndNoCompleteMonth', async () => {
    const all = await open({
      answer: () => json(200, dashboard({ missing: { month: '2026-10', siteIds: [] } })),
    })
    expect(all.wrapper.get('[data-test="all-uploaded"]').text()).toBe('All sites uploaded')
    vi.unstubAllGlobals()

    const none = await open({ answer: () => json(200, dashboard({ missing: null })) })
    expect(none.wrapper.get('[data-test="no-complete-month"]').text()).toBe(
      'No complete month in this period',
    )
  })

  it('BR05_userWithoutSitesIsToldAndNothingIsAsked', async () => {
    const { wrapper, calls } = await open({ sites: [] })

    expect(wrapper.get('[data-test="no-sites"]').text()).toBe(
      'You have no sites yet. Ask your admin.',
    )
    expect(dashboardCalls(calls)).toHaveLength(0)
  })

  it('BR05_adminWithoutSitesStillSeesTheDashboard', async () => {
    const { wrapper } = await open({ me: ADMIN_ME, sites: [] })

    expect(wrapper.find('[data-test="no-sites"]').exists()).toBe(false)
  })

  it('US10_errorsShowATranslatedBanner', async () => {
    const { wrapper } = await open({ answer: () => problem(403, 'SITE_NOT_ASSIGNED') })

    expect(wrapper.get('[data-test="load-error"]').text()).toBe("This site isn't assigned to you.")
  })

  it('US09_noTemplatesYet', async () => {
    const { wrapper, calls } = await open({ templates: [] })

    expect(wrapper.get('[data-test="no-templates"]').text()).toBe('There are no templates yet.')
    expect(dashboardCalls(calls)).toHaveLength(0)
  })

  it('BR05_deniedPageShowsAMessage', async () => {
    const { wrapper, router } = await open({ path: '/?denied=1' })

    expect(wrapper.get('[data-test="denied"]').text()).toBe("You don't have access to this.")
    expect(router.currentRoute.value.query.denied).toBe('1') // kept while the defaults are added
  })

  it('US10_chartsShowTheFirstKpiAndThePickerGoesIntoTheUrl', async () => {
    const { wrapper, router, calls } = await open()

    expect(wrapper.findAll('[data-test="vchart"]')).toHaveLength(2)
    expect(wrapper.get('[data-test="trend-table"]').text()).toContain('24.1 °C')
    expect(wrapper.get('[data-test="by-site-table"]').text()).toContain('WH-01 · Warehouse 01')

    await router.push({ query: { ...router.currentRoute.value.query, kpi: '6' } })
    await flushPromises()

    expect(wrapper.get('[data-test="trend-table"]').text()).toContain('3 %')
    expect(wrapper.find('[data-test="by-site-empty"]').exists()).toBe(true)
    expect(dashboardCalls(calls)).toHaveLength(1) // the KPI picker needs no new request
  })

  it('US12_exportPdfKeepsTheDashboardFilters', async () => {
    const { wrapper } = await open({ path: '/?templateId=10&from=2026-01&to=2026-03&siteIds=2' })

    const href = wrapper.get('[data-test="export-pdf"]').attributes('href')!
    expect(href.startsWith('/reports?')).toBe(true)
    const query = new URLSearchParams(href.split('?')[1])
    expect(Object.fromEntries(query)).toEqual({
      templateId: '10',
      from: '2026-01',
      to: '2026-03',
      siteIds: '2',
    })
  })
})
