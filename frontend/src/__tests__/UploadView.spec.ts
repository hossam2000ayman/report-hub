import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import DatePicker from 'primevue/datepicker'
import Select from 'primevue/select'
import UploadView from '@/views/UploadView.vue'
import { ApiError } from '@/api/client'
import { uploadsApi } from '@/api/uploads'
import { setLocale } from '@/i18n'
import { json, mountWith, SITES, stubServer } from './helpers'

const SUMMARIES = [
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
    locked: false,
    columnCount: 2,
    kpiCount: 1,
    siteIds: [2],
  },
]

const CLIMATE = {
  id: 10,
  nameEn: 'Climate',
  nameAr: 'المناخ',
  locked: true,
  siteIds: [1, 2],
  kpis: [
    {
      id: 5,
      code: 'avg_temp',
      nameEn: 'Avg temperature',
      nameAr: 'متوسط الحرارة',
      aggregation: 'AVG',
      columnKey: 'temperature_c',
      unit: '°C',
    },
  ],
  columns: [
    { key: 'reading_date', headerEn: 'Date', headerAr: 'التاريخ', type: 'DATE', required: true },
    {
      key: 'temperature_c',
      headerEn: 'Temperature (°C)',
      headerAr: 'درجة الحرارة (°م)',
      type: 'NUMBER',
      required: true,
      min: -30,
      max: 70,
    },
  ],
}

const ACTIVE = {
  id: 55,
  siteId: 1,
  templateId: 10,
  month: '2026-10',
  version: 2,
  status: 'ACTIVE',
  fileName: 'oct.xlsx',
  fileSize: 2048,
  rowCount: 30,
  uploadedBy: 'Sara',
  uploadedAt: '2026-11-03T14:20:00Z',
}

function server(options: { existing?: boolean } = {}) {
  return stubServer((_request, path) => {
    if (path === '/api/sites') return json(200, SITES)
    if (path === '/api/templates') return json(200, SUMMARIES)
    if (path === '/api/templates/10') return json(200, CLIMATE)
    if (path === '/api/company')
      return json(200, { nameEn: 'Acme', nameAr: 'أكمي', timezone: 'Africa/Cairo', hasLogo: false })
    if (path === '/api/uploads') {
      const items = options.existing ? [ACTIVE] : []
      return json(200, { items, page: 0, size: 1, totalItems: items.length })
    }
    if (path === '/api/uploads/55/history') {
      return json(200, [
        ACTIVE,
        { ...ACTIVE, id: 54, version: 1, status: 'SUPERSEDED', uploadedBy: 'Omar' },
      ])
    }
    return json(404, { code: 'NOT_FOUND' })
  })
}

async function mounted(options: { existing?: boolean } = {}) {
  server(options)
  const { wrapper } = mountWith(UploadView)
  await flushPromises()
  return wrapper
}

const selects = (wrapper: Awaited<ReturnType<typeof mounted>>) => wrapper.findAllComponents(Select)

async function pick(
  wrapper: Awaited<ReturnType<typeof mounted>>,
  siteId: number,
  templateId?: number,
) {
  selects(wrapper)[0]!.vm.$emit('update:modelValue', siteId)
  await flushPromises()
  if (templateId !== undefined) {
    selects(wrapper)[1]!.vm.$emit('update:modelValue', templateId)
    await flushPromises()
  }
}

function fileOf(name: string, bytes = 100) {
  const file = new File(['x'], name)
  Object.defineProperty(file, 'size', { value: bytes })
  return file
}

async function choose(wrapper: Awaited<ReturnType<typeof mounted>>, file: File) {
  const input = wrapper.find('[data-test="file-input"]')
  Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
  await input.trigger('change')
  await flushPromises()
}

describe('UploadView (S-03)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('F1/US-06: offers only active sites, and only templates assigned to the chosen site', async () => {
    const wrapper = await mounted()
    const siteOptions = selects(wrapper)[0]!.props('options') as { id: number }[]
    expect(siteOptions.map((o) => o.id)).toEqual([1, 2]) // WH-09 is deactivated (BR-08)

    await pick(wrapper, 1)
    expect((selects(wrapper)[1]!.props('options') as { id: number }[]).map((o) => o.id)).toEqual([
      10,
    ])
    expect(selects(wrapper)[1]!.props('modelValue')).toBe(10) // the only one: chosen for the user
    await pick(wrapper, 2)
    expect((selects(wrapper)[1]!.props('options') as { id: number }[]).map((o) => o.id)).toEqual([
      10, 20,
    ])
  })

  it('D-6: future months are disabled; the default is last month', async () => {
    const wrapper = await mounted()
    const picker = wrapper.findComponent(DatePicker)
    const max = picker.props('maxDate') as Date
    const now = new Date()
    expect(max.getMonth()).toBe(now.getMonth()) // up to the current month, not beyond
    const chosen = picker.props('modelValue') as Date
    const lastMonth = new Date(now.getFullYear(), now.getMonth() - 1, 1)
    expect([chosen.getFullYear(), chosen.getMonth()]).toEqual([
      lastMonth.getFullYear(),
      lastMonth.getMonth(),
    ])
  })

  it('US-08: warns before replacing an existing month and lists its versions', async () => {
    const wrapper = await mounted({ existing: true })
    await pick(wrapper, 1)
    expect(wrapper.find('[data-test="replace-warning"]').text()).toContain('version 2, by Sara')
    // each value isolated, or a Latin name scrambles the date after it in Arabic
    const isolated = wrapper.findAll('[data-test="replace-warning"] bdi')
    expect(isolated).toHaveLength(2)
    expect(isolated[0]!.text()).toBe('Sara')
    expect(wrapper.find('[data-test="history"]').text()).toContain('Omar')
    expect(wrapper.find('[data-test="history"]').text()).toContain('Replaced')
  })

  it('BR-02: the browser refuses .xls and files over 10 MB before sending', async () => {
    const wrapper = await mounted()
    await pick(wrapper, 1)
    await choose(wrapper, fileOf('old.xls'))
    expect(wrapper.find('[data-test="file-error"]').text()).toBe('Choose an .xlsx or .csv file.')
    await choose(wrapper, fileOf('big.xlsx', 10 * 1024 * 1024 + 1))
    expect(wrapper.find('[data-test="file-error"]').text()).toBe('The file is larger than 10 MB.')
    expect(wrapper.find('[data-test="send"]').attributes('disabled')).toBeDefined()
    await choose(wrapper, fileOf('Oct.XLSX'))
    expect(wrapper.find('[data-test="file-error"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="send"]').attributes('disabled')).toBeUndefined()
  })

  it('US-06: shows progress, then the accepted result', async () => {
    let finish: (value: unknown) => void = () => {}
    const send = vi.spyOn(uploadsApi, 'send').mockImplementation((_form, onProgress) => {
      onProgress({ phase: 'sending', percent: 40 })
      return new Promise((resolve) => {
        finish = (value) => {
          onProgress({ phase: 'checking' })
          resolve(value as never)
        }
      })
    })
    const wrapper = await mounted()
    await pick(wrapper, 1)
    await choose(wrapper, fileOf('oct.xlsx'))
    await wrapper.find('[data-test="send"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="progress"]').text()).toContain('40%')
    expect(send.mock.calls[0]![0]).toMatchObject({ siteId: 1, templateId: 10 })

    finish({ upload: { ...ACTIVE, version: 3, rowCount: 31 }, replacedPrevious: true, alerts: [] })
    await flushPromises()
    expect(wrapper.find('[data-test="accepted"]').text()).toContain('Accepted: 31 rows, version 3.')
    expect(wrapper.find('[data-test="accepted"]').text()).toContain('replaced version 2')
  })

  it('US-14: the result lists the upload alerts with KPI name, unit and badge', async () => {
    vi.spyOn(uploadsApi, 'send').mockResolvedValue({
      upload: { ...ACTIVE, version: 3 },
      replacedPrevious: false,
      alerts: [
        {
          kpiId: 5,
          kpiCode: 'avg_temp',
          siteId: 1,
          month: '2026-10',
          value: 36.2,
          severity: 'CRITICAL',
        },
      ],
    } as never)
    const wrapper = await mounted()
    await pick(wrapper, 1)
    await choose(wrapper, fileOf('oct.xlsx'))
    await wrapper.find('[data-test="send"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="alerts"] h2').text()).toBe('This upload breaks 1 thresholds:')
    const alert = wrapper.find('[data-test="alert"]')
    expect(alert.text()).toContain('Avg temperature')
    expect(alert.text()).toContain('36.2 °C')
    expect(alert.find('[data-test="severity"]').text()).toBe('Critical')
  })

  it('US-07: lists every error, translated, with the template min and max', async () => {
    vi.spyOn(uploadsApi, 'send').mockRejectedValue(
      new ApiError(
        422,
        {
          code: 'UPLOAD_VALIDATION_FAILED',
          errors: [
            {
              row: 15,
              column: 'Temperature (°C)',
              code: 'NOT_A_NUMBER',
              message: 'must be a number',
              value: 'abc',
            },
            {
              row: 7,
              column: 'Temperature (°C)',
              code: 'BELOW_MIN',
              message: 'must be at least -30',
              value: '-40',
            },
            {
              row: 9,
              column: 'Date',
              code: 'DATE_OUTSIDE_MONTH',
              message: 'x',
              value: '2026-11-01',
            },
          ],
          totalErrors: 5230,
          truncated: true,
        } as never,
        null,
      ),
    )
    const wrapper = await mounted()
    await pick(wrapper, 1)
    await choose(wrapper, fileOf('oct.xlsx'))
    await wrapper.find('[data-test="send"]').trigger('click')
    await flushPromises()

    const rejection = wrapper.find('[data-test="rejection"]')
    expect(rejection.text()).toContain('Nothing was saved.')
    expect(wrapper.find('[data-test="truncated"]').text()).toBe(
      'Showing the first 3 of 5230 errors.',
    )
    expect(wrapper.findAll('[data-test="error-row"]').map((r) => r.text())).toEqual([
      '7',
      '9',
      '15',
    ]) // by row
    const problems = wrapper.findAll('[data-test="error-problem"]').map((p) => p.text())
    expect(problems[0]).toBe('must be at least -30')
    expect(problems[1]).toMatch(/^date must be inside \d{4}-\d{2}$/)
    expect(problems[2]).toBe('must be a number')
    expect(wrapper.findAll('[data-test="error-value"]').map((v) => v.text())).toContain('abc')
  })

  it('RTL: row numbers and values stay left-to-right inside Arabic text', async () => {
    vi.spyOn(uploadsApi, 'send').mockRejectedValue(
      new ApiError(
        422,
        {
          code: 'UPLOAD_VALIDATION_FAILED',
          errors: [
            { row: 15, column: 'درجة الحرارة (°م)', code: 'ABOVE_MAX', message: 'x', value: '٨٠' },
          ],
          totalErrors: 1,
          truncated: false,
        } as never,
        null,
      ),
    )
    setLocale('ar')
    const wrapper = await mounted()
    await pick(wrapper, 1)
    await choose(wrapper, fileOf('oct.csv'))
    await wrapper.find('[data-test="send"]').trigger('click')
    await flushPromises()

    expect(wrapper.find('[data-test="error-row"]').attributes('dir')).toBe('ltr')
    expect(wrapper.find('[data-test="error-value"]').attributes('dir')).toBe('ltr')
    // the Arabic header is matched to the template column, so its max is used
    expect(wrapper.find('[data-test="error-problem"]').text()).toBe('يجب ألا يزيد عن 70')
  })

  it('BR-02: an unreadable file shows the hint for its reason', async () => {
    vi.spyOn(uploadsApi, 'send').mockRejectedValue(
      new ApiError(415, { code: 'UNSUPPORTED_FILE_TYPE', reason: 'BAD_ENCODING' } as never, null),
    )
    const wrapper = await mounted()
    await pick(wrapper, 1)
    await choose(wrapper, fileOf('oct.csv'))
    await wrapper.find('[data-test="send"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="banner"]').text()).toBe(
      'The CSV isn\'t UTF-8. In Excel, save it as "CSV UTF-8".',
    )
  })

  it('BR-08: an inactive-site answer is translated', async () => {
    vi.spyOn(uploadsApi, 'send').mockRejectedValue(
      new ApiError(409, { code: 'SITE_INACTIVE' }, null),
    )
    const wrapper = await mounted()
    await pick(wrapper, 1)
    await choose(wrapper, fileOf('oct.xlsx'))
    await wrapper.find('[data-test="send"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="banner"]').text()).toBe(
      "This site is deactivated and can't receive uploads.",
    )
  })
})
