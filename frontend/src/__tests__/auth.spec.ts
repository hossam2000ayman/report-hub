import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { useAuthStore } from '@/stores/auth'
import { ApiError, onSessionEvent } from '@/api/client'
import { freshPinia, json, ME, problem, stubServer } from './helpers'

describe('auth store and API client (spec F1 §4)', () => {
  beforeEach(() => {
    freshPinia()
    document.cookie = 'XSRF-TOKEN=token-123'
  })

  afterEach(() => {
    vi.unstubAllGlobals()
    document.cookie = 'XSRF-TOKEN=; max-age=0'
  })

  it('US02_signInStoresTheUser', async () => {
    stubServer(() => json(200, ME))
    const auth = useAuthStore()

    await auth.signIn('sara@acme.test', 'correct-horse-1')

    expect(auth.isSignedIn).toBe(true)
    expect(auth.hasRole('UPLOADER')).toBe(true)
    expect(auth.hasRole('ADMIN')).toBe(false)
  })

  it('ADR003_postSendsTheCsrfTokenFromTheCookie', async () => {
    const calls = stubServer(() => json(200, ME))

    await useAuthStore().signIn('sara@acme.test', 'correct-horse-1')

    expect(calls[0]!.method).toBe('POST')
    expect(calls[0]!.headers.get('X-XSRF-TOKEN')).toBe('token-123')
  })

  it('US02_failedSignInThrowsTheProblemCode', async () => {
    stubServer(() => problem(401, 'BAD_CREDENTIALS'))

    const failure = await useAuthStore()
      .signIn('sara@acme.test', 'wrong')
      .catch((error: unknown) => error)

    expect(failure).toBeInstanceOf(ApiError)
    expect((failure as ApiError).code).toBe('BAD_CREDENTIALS')
  })

  it('TOO_MANY_ATTEMPTS_retryAfterIsRead', async () => {
    stubServer(() =>
      json(429, { code: 'TOO_MANY_ATTEMPTS', status: 429 }, { 'Retry-After': '600' }),
    )

    const failure = (await useAuthStore()
      .signIn('sara@acme.test', 'x')
      .catch((error: unknown) => error)) as ApiError

    expect(failure.retryAfterSeconds).toBe(600)
  })

  it('US02_noSessionMeansSignedOutWithoutASessionEvent', async () => {
    stubServer(() => problem(401, 'NOT_AUTHENTICATED'))
    const events: string[] = []
    const stop = onSessionEvent((event) => events.push(event))
    const auth = useAuthStore()

    await auth.ensureLoaded()

    expect(auth.isSignedIn).toBe(false)
    expect(auth.loaded).toBe(true)
    expect(events).toEqual([]) // a 401 on /me is a normal answer, not "your session ended"
    stop()
  })

  it('US02_signOutForgetsTheUserEvenIfTheServerFails', async () => {
    stubServer((_request, path) =>
      path === '/api/auth/logout' ? problem(500, 'INTERNAL_ERROR') : json(200, ME),
    )
    const auth = useAuthStore()
    await auth.signIn('sara@acme.test', 'correct-horse-1')

    await auth.signOut().catch(() => {})

    expect(auth.isSignedIn).toBe(false)
  })

  it('F1_passwordChangeRequiredRaisesASessionEvent', async () => {
    stubServer(() => problem(403, 'PASSWORD_CHANGE_REQUIRED'))
    const events: string[] = []
    const stop = onSessionEvent((event) => events.push(event))

    await useAuthStore()
      .refresh()
      .catch(() => {})

    expect(events).toEqual(['PASSWORD_CHANGE_REQUIRED'])
    stop()
  })
})
