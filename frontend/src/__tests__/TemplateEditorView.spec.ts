import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import TemplateEditorView from '@/views/TemplateEditorView.vue'
import { setLocale } from '@/i18n'
import { json, mountWith, problem, SITES, stubServer, testRouter } from './helpers'

const CLIMATE = {
  id: 1,
  nameEn: 'Climate',
  nameAr: 'المناخ',
  locked: false,
  siteIds: [1],
  columnCount: 1,
  kpiCount: 1,
  columns: [
    {
      id: 10,
      key: 'temperature_c',
      headerEn: 'Temperature (°C)',
      headerAr: 'الحرارة',
      type: 'NUMBER',
      required: true,
      unit: '°C',
      min: -30,
      max: 70,
    },
  ],
  kpis: [
    {
      id: 20,
      code: 'pct_hot',
      nameEn: 'Hot',
      nameAr: 'حار',
      aggregation: 'PCT_OUTSIDE',
      columnKey: 'temperature_c',
      rowLimitOp: 'GT',
      rowLimitValue: 30,
      unit: '%',
    },
  ],
}

type Handler = (request: Request, path: string) => Response

async function editor(path: string, handler: Handler) {
  const calls = stubServer(handler)
  const router = testRouter()
  await router.push(path)
  const { wrapper } = mountWith(TemplateEditorView, router)
  await flushPromises()
  return { wrapper, router, calls }
}

/** GET sites and templates; writes answered by `write`. */
function server(template: object, write?: (request: Request) => Response): Handler {
  return (request, path) => {
    if (path === '/api/sites') return json(200, SITES)
    if (request.method !== 'GET' && write) return write(request)
    return json(200, template)
  }
}

describe('S-04 template editor (spec F3 §4)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('US04_keyFollowsTheEnglishHeaderUntilEdited', async () => {
    const { wrapper } = await editor('/templates/new', server(CLIMATE))
    const header = wrapper.get('[data-test="header-en"]')
    const key = wrapper.get('[data-test="key"]')

    await header.setValue('Humidity (%)')
    expect((key.element as HTMLInputElement).value).toBe('humidity')

    await key.setValue('hum_pct')
    await header.setValue('Relative humidity')
    expect((key.element as HTMLInputElement).value).toBe('hum_pct')
  })

  it('US04_kpiSentenceExplainsTheRowLimit', async () => {
    const { wrapper } = await editor('/templates/1/edit', server(CLIMATE))

    expect(wrapper.get('[data-test="kpi-sentence"]').text()).toBe(
      'Percentage of rows where Temperature (°C) > 30',
    )
  })

  it('US04_saveSendsTheWholeTemplateWithIds', async () => {
    const { wrapper, calls } = await editor(
      '/templates/1/edit',
      server(CLIMATE, () => json(200, CLIMATE)),
    )
    await wrapper.get('[data-test="name-en"]').setValue('Climate v2')

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    const put = calls.find((request) => request.method === 'PUT')!
    const body = await put.json()
    expect(body.nameEn).toBe('Climate v2')
    expect(body.columns[0]).toMatchObject({ id: 10, key: 'temperature_c', min: -30, max: 70 })
    expect(body.kpis[0]).toMatchObject({ id: 20, rowLimitOp: 'GT', rowLimitValue: 30 })
    expect(wrapper.get('[data-test="saved"]').text()).toBe('The template was saved.')
  })

  it('US04_serverFieldErrorsShowUnderTheirInputs', async () => {
    const { wrapper } = await editor(
      '/templates/new',
      server(CLIMATE, () =>
        problem(400, 'VALIDATION_FAILED', {
          errors: [{ column: 'columns[0].key', code: 'INVALID_KEY', message: 'x' }],
        }),
      ),
    )

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[data-test="column-row"]').text()).toContain(
      'Lower-case letters, digits and _',
    )
  })

  it('BR11_lockedTemplateFreezesColumnStructure', async () => {
    const { wrapper } = await editor('/templates/1/edit', server({ ...CLIMATE, locked: true }))

    expect(wrapper.find('[data-test="locked-banner"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="key"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="add-column"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="remove-column"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-test="header-en"]').attributes('disabled')).toBeUndefined()
  })

  it('BR11_lockedRefusalIsExplained', async () => {
    const { wrapper } = await editor(
      '/templates/1/edit',
      server({ ...CLIMATE, locked: true }, () =>
        problem(409, 'TEMPLATE_LOCKED', {
          errors: [{ column: 'columns', code: 'LOCKED', message: 'x' }],
        }),
      ),
    )

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[data-test="error"]').text()).toBe('Locked after the first upload.')
  })

  it('BR11_copyAsNewStartsFromTheTemplateWithoutIds', async () => {
    const { wrapper, calls } = await editor(
      '/templates/new?copy=1',
      server(CLIMATE, () => json(201, { ...CLIMATE, id: 2 })),
    )
    expect((wrapper.get('[data-test="name-en"]').element as HTMLInputElement).value).toBe(
      'Climate (copy)',
    )

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    const post = calls.find((request) => request.method === 'POST')!
    const body = await post.json()
    expect(body.columns[0].id).toBeUndefined()
    expect(body.kpis[0].id).toBeUndefined()
  })

  it('NFR03_arabicHeadersAreRightToLeftAndKeysLeftToRight', async () => {
    setLocale('ar')
    const { wrapper } = await editor('/templates/1/edit', server(CLIMATE))

    expect(wrapper.get('[data-test="header-ar"]').attributes('dir')).toBe('rtl')
    expect(wrapper.get('[data-test="key"]').attributes('dir')).toBe('ltr')
  })
})
