import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import ThresholdsView from '@/views/ThresholdsView.vue'
import { setLocale } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { orderProblem } from '@/utils/thresholds'
import { ADMIN_ME, json, ME, mountWith, problem, stubServer, testRouter } from './helpers'

const TEMPLATES = [
  {
    id: 10,
    nameEn: 'Climate',
    nameAr: 'المناخ',
    locked: true,
    columnCount: 3,
    kpiCount: 2,
    siteIds: [1],
  },
]

const LIST = [
  {
    kpiId: 5,
    kpiCode: 'avg_temp',
    nameEn: 'Avg temperature',
    nameAr: 'متوسط الحرارة',
    unit: '°C',
    threshold: { direction: 'ABOVE', warningValue: 30, criticalValue: 35 },
  },
  {
    kpiId: 6,
    kpiCode: 'avg_humidity',
    nameEn: 'Avg humidity',
    nameAr: 'متوسط الرطوبة',
    unit: '%',
    threshold: null,
  },
]

async function open(me: object = ADMIN_ME, onPut?: (body: unknown) => Response) {
  const calls = stubServer(async (request, path) => {
    if (path === '/api/me') return json(200, me)
    if (path === '/api/templates') return json(200, TEMPLATES)
    if (path === '/api/thresholds') return json(200, LIST)
    if (request.method === 'PUT' && path === '/api/thresholds/6') {
      const body = await request.json()
      return onPut
        ? onPut(body)
        : json(200, { ...LIST[1], threshold: body, recalculated: { warning: 41, critical: 7 } })
    }
    if (request.method === 'DELETE' && path === '/api/thresholds/5')
      return new Response(null, { status: 204 })
    return json(404, {})
  })
  const router = testRouter()
  await router.push('/')
  const result = mountWith(ThresholdsView, router)
  await useAuthStore().refresh()
  await flushPromises()
  await flushPromises()
  return { ...result, calls }
}

describe('Thresholds S-08 (spec F7 §4)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('US13_tableShowsEveryKpiWithItsLimits', async () => {
    const { wrapper } = await open()

    const rows = wrapper.findAll('[data-test="table"] tbody tr')
    expect(rows).toHaveLength(2)
    expect(rows[0]!.text()).toContain('Avg temperature')
    expect(rows[0]!.text()).toContain('Too high (above)')
    expect(rows[0]!.text()).toContain('30 °C')
    expect(rows[0]!.text()).toContain('35 °C')
    expect(rows[1]!.text()).toContain('No threshold')
  })

  it('US13_viewersSeeNoEditOrRemove', async () => {
    const { wrapper } = await open({ ...ME, role: 'VIEWER' })

    expect(wrapper.findAll('[data-test="table"] tbody tr')).toHaveLength(2)
    expect(wrapper.find('[data-test="edit"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="remove"]').exists()).toBe(false)
  })

  it('US13_dialogSentenceFollowsDirection', async () => {
    const { wrapper } = await open()
    await wrapper.findAll('[data-test="edit"]')[0]!.trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-test="sentence"]').text()).toBe(
      'Warning when Avg temperature ≥ 30 °C, critical when ≥ 35 °C',
    )
  })

  it('US13_clientRejectsWrongOrder', () => {
    expect(orderProblem('ABOVE', 35, 30)).toBe('WRONG_ORDER')
    expect(orderProblem('ABOVE', 30, 30)).toBe('WRONG_ORDER')
    expect(orderProblem('BELOW', 30, 40)).toBe('WRONG_ORDER')
    expect(orderProblem('BELOW', 40, 30)).toBeNull()
    expect(orderProblem('ABOVE', null, 30)).toBe('REQUIRED')
  })

  it('BR12_saveShowsTheRecalculatedCounts', async () => {
    const { wrapper, calls } = await open()
    await wrapper.findAll('[data-test="edit"]')[1]!.trigger('click')
    await flushPromises()
    const dialog = wrapper.getComponent({ name: 'ThresholdDialog' })
    dialog.vm.$.exposed!.fill('BELOW', 40, 30)
    await flushPromises()
    await wrapper.get('[data-test="save"]').trigger('click')
    await flushPromises()

    const put = calls.find((c) => c.method === 'PUT')!
    expect(new URL(put.url).pathname).toBe('/api/thresholds/6')
    expect(put.headers.get('Content-Type')).toContain('application/json')
    expect(wrapper.get('[data-test="saved"]').text()).toBe('Recalculated: 41 warnings, 7 critical.')
    setLocale('ar') // the notice follows a language switch
    await flushPromises()
    expect(wrapper.get('[data-test="saved"]').text()).toBe('تمت إعادة الحساب: 41 تحذير، 7 حرج.')
  })

  it('US13_serverFieldErrorIsShownInTheDialog', async () => {
    const { wrapper } = await open(ADMIN_ME, () =>
      problem(400, 'VALIDATION_FAILED', {
        errors: [{ column: 'criticalValue', code: 'WRONG_ORDER', message: 'x' }],
      }),
    )
    await wrapper.findAll('[data-test="edit"]')[1]!.trigger('click')
    await flushPromises()
    wrapper.getComponent({ name: 'ThresholdDialog' }).vm.$.exposed!.fill('ABOVE', 1, 2)
    await flushPromises()
    await wrapper.get('[data-test="save"]').trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-test="critical-error"]').text()).toBe(
      'Critical must be beyond warning in the chosen direction.',
    )
  })

  it('D1_removeAsksFirstThenCallsDelete', async () => {
    const { wrapper, calls } = await open()
    await wrapper.findAll('[data-test="remove"]')[0]!.trigger('click')
    await flushPromises()

    expect(wrapper.get('[data-test="remove-confirm"]').text()).toContain(
      'All stored months of this KPI become OK.',
    )
    expect(calls.some((c) => c.method === 'DELETE')).toBe(false)
    await wrapper.get('[data-test="remove-yes"]').trigger('click')
    await flushPromises()

    expect(calls.some((c) => c.method === 'DELETE')).toBe(true)
  })

  it('D7_arabicSentenceKeepsNumbersLtr', async () => {
    setLocale('ar')
    const { wrapper } = await open()
    await wrapper.findAll('[data-test="edit"]')[0]!.trigger('click')
    await flushPromises()

    const sentence = wrapper.get('[data-test="sentence"]')
    expect(sentence.text()).toContain('متوسط الحرارة')
    expect(sentence.findAll('[dir="ltr"]').map((n) => n.text())).toEqual(['≥ 30 °C', '≥ 35 °C'])
  })
})
