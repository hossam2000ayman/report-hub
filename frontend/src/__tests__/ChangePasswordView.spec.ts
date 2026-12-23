import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import ChangePasswordView from '@/views/ChangePasswordView.vue'
import { setLocale } from '@/i18n'
import { json, ME, mountWith, problem, stubServer, testRouter } from './helpers'

async function fill(current: string, next: string, repeat: string) {
  const router = testRouter()
  await router.push('/change-password')
  const { wrapper } = mountWith(ChangePasswordView, router)
  await wrapper.get('#current').setValue(current)
  await wrapper.get('#new').setValue(next)
  await wrapper.get('#repeat').setValue(repeat)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  return { wrapper, router }
}

describe('Change password (spec F1 §4, US-02 temporary password)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('US02_mismatchIsCaughtBeforeAnyRequest', async () => {
    const calls = stubServer(() => json(200, ME))

    const { wrapper } = await fill('temporary-pass-1', 'my-own-password-2', 'something-else-3')

    expect(wrapper.get('[data-test="repeat-error"]').text()).toBe(
      'The two new passwords are different.',
    )
    expect(calls).toHaveLength(0)
  })

  it('US02_tooShortIsCaughtBeforeAnyRequest', async () => {
    const calls = stubServer(() => json(200, ME))

    const { wrapper } = await fill('temporary-pass-1', 'short', 'short')

    expect(wrapper.get('[data-test="new-error"]').text()).toBe('Use at least 10 characters.')
    expect(calls).toHaveLength(0)
  })

  it('US02_wrongCurrentPasswordShowsOnThatField', async () => {
    stubServer(() =>
      problem(400, 'VALIDATION_FAILED', {
        errors: [{ column: 'currentPassword', code: 'WRONG_PASSWORD', message: 'x' }],
      }),
    )

    const { wrapper } = await fill('wrong-pass-1', 'my-own-password-2', 'my-own-password-2')

    expect(wrapper.get('[data-test="current-error"]').text()).toBe(
      'The current password is incorrect.',
    )
    expect(wrapper.find('[data-test="error"]').exists()).toBe(false)
  })

  it('US02_successGoesHome', async () => {
    stubServer((_request, path) =>
      path === '/api/me/password' ? new Response(null, { status: 204 }) : json(200, ME),
    )

    const { router } = await fill('temporary-pass-1', 'my-own-password-2', 'my-own-password-2')

    expect(router.currentRoute.value.name).toBe('home')
    expect(router.currentRoute.value.query.passwordChanged).toBe('1')
  })
})
