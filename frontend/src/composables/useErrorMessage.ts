import { useI18n } from 'vue-i18n'
import { ApiError } from '@/api/client'

/**
 * Turns any error into a translated message from the stable `code` (api-conventions); never the
 * server's English `detail`. A failed fetch (no answer at all) becomes NETWORK.
 */
export function useErrorMessage() {
  const { t, te } = useI18n()

  function messageFor(error: unknown): string {
    if (error instanceof ApiError) {
      if (error.code === 'TOO_MANY_ATTEMPTS') {
        const minutes = Math.max(1, Math.ceil((error.retryAfterSeconds ?? 60) / 60))
        return t('errors.TOO_MANY_ATTEMPTS', { minutes })
      }
      const key = `errors.${error.code}`
      return te(key) ? t(key) : t('errors.UNKNOWN')
    }
    if (error instanceof TypeError) {
      return t('errors.NETWORK')
    }
    return t('errors.UNKNOWN')
  }

  /** The translated message for one field's server error, or undefined. */
  function fieldMessage(error: unknown, field: string): string | undefined {
    if (!(error instanceof ApiError)) {
      return undefined
    }
    const fieldError = error.fieldError(field)
    if (!fieldError) {
      return undefined
    }
    // A field may have its own wording for a shared code (e.g. TOO_LONG for passwords counts bytes).
    const specific = `fieldErrors.byField.${field}.${fieldError.code}`
    if (/^\w+$/.test(field) && te(specific)) {
      return t(specific)
    }
    const key = `fieldErrors.${fieldError.code}`
    return te(key) ? t(key) : fieldError.message
  }

  return { messageFor, fieldMessage }
}
