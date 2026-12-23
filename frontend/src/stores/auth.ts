import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { api, ApiError, unwrap } from '@/api/client'
import type { components } from '@/api/schema'

export type Me = components['schemas']['Me']
export type Role = components['schemas']['Role']

/**
 * Who is signed in (spec F1 §4). The server is the only judge of access: this store only drives
 * what the UI shows and where it navigates.
 */
export const useAuthStore = defineStore('auth', () => {
  const me = ref<Me | null>(null)
  const loaded = ref(false)
  let loading: Promise<void> | null = null

  const isSignedIn = computed(() => me.value !== null)
  const mustChangePassword = computed(() => me.value?.mustChangePassword ?? false)

  function hasRole(...roles: Role[]): boolean {
    return me.value !== null && roles.includes(me.value.role)
  }

  /**
   * GET /api/me once per page load. Also the CSRF bootstrap: the answer (200 or 401) sets the
   * XSRF-TOKEN cookie needed by the first POST (api-conventions).
   */
  function ensureLoaded(): Promise<void> {
    if (loaded.value) {
      return Promise.resolve()
    }
    loading ??= refresh().finally(() => {
      loaded.value = true
      loading = null
    })
    return loading
  }

  async function refresh(): Promise<void> {
    try {
      me.value = await unwrap(api.GET('/me'))
    } catch (error) {
      if (error instanceof ApiError && error.status === 401) {
        me.value = null
        return
      }
      throw error
    }
  }

  async function signIn(email: string, password: string): Promise<Me> {
    const signedIn = await unwrap(api.POST('/auth/login', { body: { email, password } }))
    me.value = signedIn
    loaded.value = true
    return signedIn
  }

  async function signOut(): Promise<void> {
    try {
      await unwrap(api.POST('/auth/logout'))
    } finally {
      clear() // even if the server is unreachable, this tab forgets the user
    }
  }

  async function changePassword(currentPassword: string, newPassword: string): Promise<void> {
    await unwrap(api.PUT('/me/password', { body: { currentPassword, newPassword } }))
    await refresh() // mustChangePassword is now false
  }

  /** The server ended the session (401): forget the user without calling the server. */
  function clear(): void {
    me.value = null
    loaded.value = true
  }

  return {
    me,
    loaded,
    isSignedIn,
    mustChangePassword,
    hasRole,
    ensureLoaded,
    refresh,
    signIn,
    signOut,
    changePassword,
    clear,
  }
})
