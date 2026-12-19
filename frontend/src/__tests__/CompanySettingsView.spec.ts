import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import CompanySettingsView from '@/views/CompanySettingsView.vue'
import { setLocale } from '@/i18n'
import { companyApi } from '@/api/sites'
import { ApiError } from '@/api/client'
import { json, mountWith, problem, stubServer, testRouter } from './helpers'

const COMPANY = { nameEn: 'Acme', nameAr: 'أكمي', timezone: 'Africa/Cairo', hasLogo: false }

async function settingsPage(handler = (_r: Request, _p: string) => json(200, COMPANY)) {
  const calls = stubServer(handler)
  const { wrapper } = mountWith(CompanySettingsView, testRouter())
  await flushPromises()
  return { wrapper, calls }
}

async function chooseFile(
  wrapper: Awaited<ReturnType<typeof settingsPage>>['wrapper'],
  file: File,
) {
  const input = wrapper.get('[data-test="logo-input"]')
  Object.defineProperty(input.element, 'files', { value: [file], configurable: true })
  await input.trigger('change')
  await flushPromises()
}

describe('S-09 company settings (spec F2 §4)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => {
    vi.unstubAllGlobals()
    vi.restoreAllMocks()
  })

  it('US17_showsTheSavedSettings', async () => {
    const { wrapper } = await settingsPage()

    expect((wrapper.get('[data-test="name-en"]').element as HTMLInputElement).value).toBe('Acme')
    expect(wrapper.get('[data-test="no-logo"]').text()).toBe('No logo')
  })

  it('US17_saveSendsNamesAndTimeZone', async () => {
    const { wrapper, calls } = await settingsPage()
    await wrapper.get('[data-test="name-en"]').setValue('Acme Facilities')

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    const put = calls.find((request) => request.method === 'PUT')!
    expect(await put.json()).toEqual({
      nameEn: 'Acme Facilities',
      nameAr: 'أكمي',
      timezone: 'Africa/Cairo',
    })
    expect(wrapper.get('[data-test="notice"]').text()).toBe('Company settings were saved.')
  })

  /** Browser check found it: a message shown in Arabic stayed Arabic after switching to English. */
  it('NFR03_messagesFollowALanguageSwitch', async () => {
    const { wrapper } = await settingsPage()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('[data-test="notice"]').text()).toBe('Company settings were saved.')

    setLocale('ar')
    await flushPromises()

    expect(wrapper.get('[data-test="notice"]').text()).toBe('تم حفظ إعدادات الشركة.')
  })

  it('US17_unknownTimeZoneShowsUnderTheField', async () => {
    const { wrapper } = await settingsPage((request) =>
      request.method === 'PUT'
        ? problem(400, 'VALIDATION_FAILED', {
            errors: [{ column: 'timezone', code: 'UNKNOWN_TIME_ZONE', message: 'x' }],
          })
        : json(200, COMPANY),
    )

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.text()).toContain('Choose a region time zone')
  })

  it('US17_logoWrongTypeOrTooBigIsRefusedBeforeUpload', async () => {
    const { wrapper, calls } = await settingsPage()

    await chooseFile(wrapper, new File(['<svg/>'], 'logo.svg', { type: 'image/svg+xml' }))
    expect(wrapper.get('[data-test="logo-error"]').text()).toBe(
      'Only PNG or JPEG images are allowed.',
    )

    await chooseFile(
      wrapper,
      new File([new Uint8Array(1024 * 1024 + 1)], 'big.png', { type: 'image/png' }),
    )
    expect(wrapper.get('[data-test="logo-error"]').text()).toBe('The file is too large.')
    expect(calls.filter((request) => request.method === 'PUT')).toHaveLength(0)
  })

  // jsdom's FormData can't go through Node's fetch, so the upload call itself is stubbed here; the
  // real multipart request is covered by the backend tests and checked in the browser.
  it('US17_logoUploadShowsTheLogo', async () => {
    const upload = vi.spyOn(companyApi, 'uploadLogo').mockResolvedValue(undefined as never)
    const { wrapper } = await settingsPage()
    const file = new File([new Uint8Array([0x89, 0x50])], 'logo.png', { type: 'image/png' })

    await chooseFile(wrapper, file)

    expect(upload).toHaveBeenCalledWith(file)
    expect(wrapper.find('[data-test="logo"]').exists()).toBe(true)
    expect(wrapper.get('[data-test="notice"]').text()).toBe('The logo was saved.')
  })

  it('US17_serverRejectionOfTheLogoIsShown', async () => {
    vi.spyOn(companyApi, 'uploadLogo').mockRejectedValue(
      new ApiError(415, { code: 'UNSUPPORTED_FILE_TYPE' }, null),
    )
    const { wrapper } = await settingsPage()

    await chooseFile(wrapper, new File([new Uint8Array([1, 2])], 'fake.png', { type: 'image/png' }))

    expect(wrapper.get('[data-test="logo-error"]').text()).toBe(
      'Only PNG or JPEG images are allowed.',
    )
  })
})
