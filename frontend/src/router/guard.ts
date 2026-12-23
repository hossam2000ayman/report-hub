import type { RouteLocationNormalized, RouteLocationRaw, RouteRecordNameGeneric } from 'vue-router'
import type { Role } from '@/stores/auth'

/** What a route needs; set on each route's `meta`. */
declare module 'vue-router' {
  interface RouteMeta {
    /** Reachable without signing in (only the sign-in page). */
    public?: boolean
    /** Only these roles (the server checks again; this only avoids showing a page that fails). */
    roles?: Role[]
    /** 'blank' = no app menu (sign-in, forced password change); default 'shell'. */
    layout?: 'blank' | 'shell'
  }
}

/** The part of the auth store the guard needs (keeps the guard a plain, testable function). */
export interface AuthState {
  ensureLoaded(): Promise<void>
  isSignedIn: boolean
  mustChangePassword: boolean
  hasRole(...roles: Role[]): boolean
}

/**
 * Only same-app paths: `/users?x=1` yes; `//evil.example`, `https://…` or `/\evil` no. Stops an
 * attacker's link (`/sign-in?redirect=https://evil`) from sending users elsewhere after sign-in.
 */
export function safeRedirect(value: unknown): string {
  if (typeof value !== 'string' || !value.startsWith('/') || value.startsWith('//')) {
    return '/'
  }
  if (value.includes('\\') || value.startsWith('/sign-in')) {
    return '/'
  }
  return value
}

/** The parts of a route the guard reads (a resolved or a normalized route both fit). */
export type GuardTarget = Pick<RouteLocationNormalized, 'meta' | 'query' | 'fullPath'> & {
  name?: RouteRecordNameGeneric | null
}

/** Spec F1 §4 route guards. */
export async function authGuard(
  to: GuardTarget,
  auth: AuthState,
): Promise<true | RouteLocationRaw> {
  await auth.ensureLoaded()

  if (to.meta.public) {
    return auth.isSignedIn ? safeRedirect(to.query.redirect) : true
  }
  if (!auth.isSignedIn) {
    return { name: 'sign-in', query: { redirect: to.fullPath } }
  }
  if (auth.mustChangePassword && to.name !== 'change-password') {
    return { name: 'change-password' }
  }
  if (to.meta.roles && !auth.hasRole(...to.meta.roles)) {
    return { name: 'home', query: { denied: '1' } }
  }
  return true
}
