import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import UserDialog from '@/components/users/UserDialog.vue'
import { setLocale } from '@/i18n'
import { json, mountWith, problem, SITES, stubServer, testRouter, userRow } from './helpers'

async function dialog(user: ReturnType<typeof userRow> | null, selfId = 100) {
  const { wrapper } = mountWith(UserDialog, testRouter(), {
    props: { user, sites: SITES, selfId, visible: false },
  })
  await wrapper.setProps({ visible: true }) // opening fills the form
  await flushPromises()
  return wrapper
}

describe('User dialog (spec F1 §4 S-06)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('US01_createSendsTheFormWithAGeneratedPassword', async () => {
    const calls = stubServer(() => json(201, userRow({ id: 50 })))
    const wrapper = await dialog(null)
    const generated = (wrapper.get('[data-test="password"]').element as HTMLInputElement).value
    expect(generated).toHaveLength(16)

    await wrapper.get('[data-test="email"]').setValue('omar@acme.test')
    await wrapper.get('[data-test="name"]').setValue('Omar')
    await wrapper.get('form').trigger('submit')
    await flushPromises()

    const body = await calls[0]!.json()
    expect(body).toEqual({
      email: 'omar@acme.test',
      displayName: 'Omar',
      role: 'VIEWER',
      temporaryPassword: generated,
      siteIds: [],
    })
    expect(wrapper.emitted('saved')![0]![1]).toBe(generated)
  })

  it('US01_noSitesShowsAWarning', async () => {
    const wrapper = await dialog(null)

    expect(wrapper.find('[data-test="no-sites"]').exists()).toBe(true)
  })

  it('US01_adminRoleHidesTheSitePicker', async () => {
    const wrapper = await dialog(userRow({ role: 'ADMIN', siteIds: [] }))

    expect(wrapper.find('[data-test="sites-field"]').exists()).toBe(false)
  })

  it('D6_ownRoleAndStatusAreLocked', async () => {
    const wrapper = await dialog(userRow({ id: 100, role: 'ADMIN', siteIds: [] }), 100)

    expect(wrapper.find('[data-test="self-hint"]').exists()).toBe(true)
  })

  it('US01_duplicateEmailIsShown', async () => {
    stubServer(() => problem(409, 'DUPLICATE'))
    const wrapper = await dialog(null)
    await wrapper.get('[data-test="email"]').setValue('omar@acme.test')
    await wrapper.get('[data-test="name"]').setValue('Omar')

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.get('[data-test="dialog-error"]').text()).toBe('This already exists.')
    expect(wrapper.emitted('saved')).toBeUndefined()
  })

  it('US01_serverFieldErrorShowsUnderTheField', async () => {
    stubServer(() =>
      problem(400, 'VALIDATION_FAILED', {
        errors: [{ column: 'email', code: 'INVALID_EMAIL', message: 'x' }],
      }),
    )
    const wrapper = await dialog(null)
    await wrapper.get('[data-test="email"]').setValue('not-an-email')

    await wrapper.get('form').trigger('submit')
    await flushPromises()

    expect(wrapper.text()).toContain('Enter a valid email address.')
    expect(wrapper.find('[data-test="dialog-error"]').exists()).toBe(false)
  })
})
