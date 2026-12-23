import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises } from '@vue/test-utils'
import SignInView from '@/views/SignInView.vue'
import { setLocale } from '@/i18n'
import { json, ME, mountWith, problem, stubServer, testRouter } from './helpers'

async function signInWith(response: () => Response, path = '/sign-in?redirect=/users') {
  stubServer(response)
  const router = testRouter()
  await router.push(path)
  const { wrapper } = mountWith(SignInView, router)
  await wrapper.get('[data-test="email"]').setValue('sara@acme.test')
  await wrapper.get('#password').setValue('correct-horse-1')
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  return { wrapper, router }
}

describe('S-01 sign in (spec F1 §4)', () => {
  beforeEach(() => setLocale('en'))
  afterEach(() => vi.unstubAllGlobals())

  it('US02_successGoesToTheRequestedPage', async () => {
    const { router } = await signInWith(() => json(200, ME))

    expect(router.currentRoute.value.fullPath).toBe('/users')
  })

  it('US02_temporaryPasswordGoesToTheChangePage', async () => {
    const { router } = await signInWith(() => json(200, { ...ME, mustChangePassword: true }))

    expect(router.currentRoute.value.name).toBe('change-password')
  })

  it('F1_unsafeRedirectIsIgnored', async () => {
    const { router } = await signInWith(() => json(200, ME), '/sign-in?redirect=//evil.example')

    expect(router.currentRoute.value.fullPath).toBe('/')
  })

  it('US02_badCredentialsShowsTheTranslatedMessage', async () => {
    const { wrapper, router } = await signInWith(() => problem(401, 'BAD_CREDENTIALS'))

    expect(wrapper.get('[data-test="error"]').text()).toBe('Email or password is incorrect.')
    expect(router.currentRoute.value.name).toBe('sign-in')
  })

  it('TOO_MANY_ATTEMPTS_showsTheWaitInMinutes', async () => {
    const { wrapper } = await signInWith(() =>
      json(429, { code: 'TOO_MANY_ATTEMPTS', status: 429 }, { 'Retry-After': '540' }),
    )

    expect(wrapper.get('[data-test="error"]').text()).toBe(
      'Too many attempts. Try again in 9 minutes.',
    )
  })

  it('NFR03_arabicMessages', async () => {
    setLocale('ar')
    const { wrapper } = await signInWith(() => problem(401, 'BAD_CREDENTIALS'))

    expect(document.documentElement.dir).toBe('rtl')
    expect(wrapper.get('[data-test="error"]').text()).toBe(
      'البريد الإلكتروني أو كلمة المرور غير صحيحة.',
    )
  })

  it('F1_networkFailureIsExplained', async () => {
    const { wrapper } = await signInWith(() => {
      throw new TypeError('Failed to fetch')
    })

    expect(wrapper.get('[data-test="error"]').text()).toContain("Can't reach the server")
  })
})
