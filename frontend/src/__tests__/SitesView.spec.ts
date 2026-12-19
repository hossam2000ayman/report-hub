import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import SitesView from '@/views/SitesView.vue'
import SiteDialog from '@/components/sites/SiteDialog.vue'
import { setLocale } from '@/i18n'
import { json, mountWith, problem, SITES, stubServer, testRouter } from './helpers'

async function sitesPage() {
  stubServer(() => json(200, SITES))
  const { wrapper } = mountWith(SitesView, testRouter())
  await flushPromises()
  return wrapper
}

async function dialog(site: (typeof SITES)[number] | null) {
  const { wrapper } = mountWith(SiteDialog, testRouter(), { props: { site, visible: false } })
  await wrapper.setProps({ visible: true })
  await flushPromises()
  return wrapper
}

describe('S-05 sites (spec F2 §4)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('BR08_inactiveSitesHiddenUntilAsked', async () => {
    const wrapper = await sitesPage()
    expect(wrapper.findAll('[data-test="code"]').map((c) => c.text())).toEqual(['WH-01', 'WH-02'])

    await wrapper.get('[data-test="show-inactive"] input').setValue(true)

    expect(wrapper.findAll('[data-test="code"]').map((c) => c.text())).toEqual([
      'WH-01',
      'WH-02',
      'WH-09',
    ])
  })

  it('NFR03_arabicNamesAndCodesStayLeftToRight', async () => {
    setLocale('ar')
    const wrapper = await sitesPage()

    expect(wrapper.text()).toContain('مستودع 01')
    expect(wrapper.get('[data-test="code"]').attributes('dir')).toBe('ltr')
  })

  it('US03_createSendsTheUpperCasedCode', async () => {
    const calls = stubServer(() => json(201, { ...SITES[0]!, id: 20, code: 'WH-14' }))
    const wrapper = await dialog(null)

    await wrapper.get('[data-test="code"]').setValue(' wh-14 ')
    await wrapper.get('[data-test="name-en"]').setValue('Warehouse 14')
    await wrapper.get('[data-test="name-ar"]').setValue('مستودع 14')
    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(await calls[0]!.json()).toEqual({
      code: 'WH-14',
      nameEn: 'Warehouse 14',
      nameAr: 'مستودع 14',
      active: true,
    })
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })

  it('US03_duplicateCodeIsShown', async () => {
    stubServer(() => problem(409, 'DUPLICATE'))
    const wrapper = await dialog(null)
    await wrapper.get('[data-test="code"]').setValue('WH-01')

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[data-test="dialog-error"]').text()).toBe('This already exists.')
  })

  it('BR08_deactivatingExplainsTheConsequenceFirst', async () => {
    const wrapper = await dialog(SITES[0]!)
    expect(wrapper.find('[data-test="deactivate-warning"]').exists()).toBe(false)

    await wrapper.get('[data-test="active"] input').setValue(false)

    expect(wrapper.get('[data-test="deactivate-warning"]').text()).toContain(
      "can't receive uploads",
    )
    expect(wrapper.get('[data-test="save"]').text()).toBe('Deactivate and save')
  })

  it('US03_serverFieldErrorShowsUnderTheField', async () => {
    stubServer(() =>
      problem(400, 'VALIDATION_FAILED', {
        errors: [{ column: 'code', code: 'INVALID_CODE', message: 'x' }],
      }),
    )
    const wrapper = await dialog(null)

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.text()).toContain('Use 2–20 letters, digits or -')
    expect(wrapper.find('[data-test="dialog-error"]').exists()).toBe(false)
  })
})
