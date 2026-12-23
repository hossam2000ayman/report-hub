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

  it('NFR06_demoBannerSignsInWithOneClick', async () => {
    const calls = stubServer(async (request, path) => {
      if (path === '/api/demo')
        return json(200, {
          accounts: [
            { email: 'uploader@demo.reporthub.dev', role: 'UPLOADER' },
            { email: 'viewer@demo.reporthub.dev', role: 'VIEWER' },
          ],
          password: 'public-demo-123',
          resetsAt: '03:00',
          timezone: 'Africa/Cairo',
        })
      if (path === '/api/auth/login') return json(200, { ...ME, role: 'VIEWER' })
      return json(200, ME)
    })
    const router = testRouter()
    await router.push('/sign-in')
    const { wrapper } = mountWith(SignInView, router)
    await flushPromises()

    expect(wrapper.get('[data-test="demo-banner"]').text()).toContain('resets every night at 03:00')
    expect(wrapper.find('[data-test="demo-admin"]').exists()).toBe(false) // never offered
    await wrapper.get('[data-test="demo-viewer"]').trigger('click')
    await flushPromises()

    const login = calls.find((c) => new URL(c.url).pathname === '/api/auth/login')!
    expect(await login.clone().json()).toEqual({
      email: 'viewer@demo.reporthub.dev',
      password: 'public-demo-123',
    })
    expect(router.currentRoute.value.name).toBe('home')
  })

  it('NFR06_noBannerOutsideTheDemo', async () => {
    const { wrapper } = await signInWith(() => problem(404, 'NOT_FOUND'))

    expect(wrapper.find('[data-test="demo-banner"]').exists()).toBe(false)
  })

  it('H4_passwordToggleIsAnAccessibleButton', async () => {
    stubServer(() => problem(404, 'NOT_FOUND'))
    const router = testRouter()
    await router.push('/sign-in')
    const { wrapper } = mountWith(SignInView, router)
    await flushPromises()
    const input = wrapper.get('#password')
    const toggle = wrapper.get('[data-test="toggle-password"]')

    expect(input.attributes('type')).toBe('password')
    expect(input.attributes('aria-expanded')).toBeUndefined() // no popup semantics on a textbox
    expect(toggle.attributes('aria-pressed')).toBe('false')
    expect(toggle.attributes('aria-label')).toBe('Show password')
    await toggle.trigger('click')
    expect(input.attributes('type')).toBe('text')
    expect(toggle.attributes('aria-pressed')).toBe('true')
    expect(toggle.attributes('aria-label')).toBe('Hide password')
  })
})
