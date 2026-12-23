import type { Router } from 'vue-router'
import { onSessionEvent } from '@/api/client'
import { useAuthStore } from '@/stores/auth'

/**
 * Spec F1 §4: any API 401 → back to sign-in (keeping where the user was); any 403
 * PASSWORD_CHANGE_REQUIRED → the change-password page.
 */
export function connectSessionEvents(router: Router): () => void {
  return onSessionEvent((event) => {
    const current = router.currentRoute.value
    if (event === 'SESSION_ENDED') {
      useAuthStore().clear()
      if (!current.meta.public) {
        void router.push({ name: 'sign-in', query: { redirect: current.fullPath, ended: '1' } })
      }
    } else if (current.name !== 'change-password') {
      void useAuthStore().refresh()
      void router.push({ name: 'change-password' })
    }
  })
}
