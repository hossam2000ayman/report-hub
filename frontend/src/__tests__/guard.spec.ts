import { describe, expect, it } from 'vitest'
import { authGuard, safeRedirect, type AuthState } from '@/router/guard'
import { testRouter } from './helpers'
import type { Role } from '@/stores/auth'

function auth(state: Partial<{ signedIn: boolean; mustChange: boolean; role: Role }>): AuthState {
  return {
    ensureLoaded: async () => {},
    isSignedIn: state.signedIn ?? false,
    mustChangePassword: state.mustChange ?? false,
    hasRole: (...roles: Role[]) => state.role !== undefined && roles.includes(state.role),
  }
}

const router = testRouter()
const route = (path: string) => router.resolve(path)

describe('route guard (spec F1 §4)', () => {
  it('F1_signedOutUserGoesToSignInWithRedirect', async () => {
    expect(await authGuard(route('/users?page=2'), auth({}))).toEqual({
      name: 'sign-in',
      query: { redirect: '/users?page=2' },
    })
  })

  it('F1_signInPageIsOpenWhenSignedOut', async () => {
    expect(await authGuard(route('/sign-in'), auth({}))).toBe(true)
  })

  it('F1_signedInUserOnSignInPageGoesToRedirect', async () => {
    const to = route('/sign-in?redirect=/users')
    expect(await authGuard(to, auth({ signedIn: true, role: 'ADMIN' }))).toBe('/users')
  })

  it('US02_temporaryPasswordForcesTheChangePage', async () => {
    const state = auth({ signedIn: true, mustChange: true, role: 'VIEWER' })
    expect(await authGuard(route('/'), state)).toEqual({ name: 'change-password' })
    expect(await authGuard(route('/change-password'), state)).toBe(true)
  })

  it('BR05_wrongRoleGoesHomeWithMessage', async () => {
    const state = auth({ signedIn: true, role: 'VIEWER' })
    expect(await authGuard(route('/users'), state)).toEqual({
      name: 'home',
      query: { denied: '1' },
    })
    expect(await authGuard(route('/users'), auth({ signedIn: true, role: 'ADMIN' }))).toBe(true)
  })
})

describe('safeRedirect (open-redirect protection)', () => {
  it.each([
    ['/users?page=2', '/users?page=2'],
    ['//evil.example', '/'],
    ['https://evil.example', '/'],
    ['/\\evil.example', '/'],
    ['/sign-in', '/'],
    [undefined, '/'],
    [['/a', '/b'], '/'],
  ])('F1_safeRedirect(%j) = %s', (value, expected) => {
    expect(safeRedirect(value)).toBe(expected)
  })
})
