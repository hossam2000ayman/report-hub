import createClient, { type Middleware } from 'openapi-fetch'
import type { components, paths } from './schema'

export type Problem = components['schemas']['Problem']
export type FieldError = components['schemas']['FieldError']

/**
 * An API answer with an error status, carrying the problem+json body (api-conventions). The UI
 * shows a translated message from the stable `code`, never `detail` (English, for logs).
 */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly fieldErrors: FieldError[]
  /** Seconds from the Retry-After header (429, 503), if present. */
  readonly retryAfterSeconds: number | null
  /** The whole problem body, for members some answers add (e.g. `totalErrors`, `reason`). */
  readonly body: Readonly<Record<string, unknown>>

  constructor(status: number, problem: Partial<Problem>, retryAfter: string | null) {
    super(problem.detail ?? `HTTP ${status}`)
    this.name = 'ApiError'
    this.status = status
    this.code = problem.code ?? (status >= 500 ? 'INTERNAL_ERROR' : 'UNKNOWN')
    this.fieldErrors = problem.errors ?? []
    this.body = problem as Record<string, unknown>
    const seconds = retryAfter === null ? NaN : Number.parseInt(retryAfter, 10)
    this.retryAfterSeconds = Number.isFinite(seconds) && seconds > 0 ? seconds : null
  }

  /** The error for one request field (e.g. `currentPassword`), if the server named it. */
  fieldError(field: string): FieldError | undefined {
    return this.fieldErrors.find((error) => error.column === field)
  }
}

/** What the app must react to wherever it happens: the session ended or a password must change. */
export type SessionEvent = 'SESSION_ENDED' | 'PASSWORD_CHANGE_REQUIRED'
type SessionListener = (event: SessionEvent) => void
const listeners = new Set<SessionListener>()

export function onSessionEvent(listener: SessionListener): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/**
 * For requests made outside the typed client (file uploads with progress): the same reactions to
 * 401 and PASSWORD_CHANGE_REQUIRED as {@link api}'s middleware.
 */
export function reportAnswer(status: number, code: string | undefined): void {
  if (status === 401) {
    listeners.forEach((listener) => listener('SESSION_ENDED'))
  }
  if (status === 403 && code === 'PASSWORD_CHANGE_REQUIRED') {
    listeners.forEach((listener) => listener('PASSWORD_CHANGE_REQUIRED'))
  }
}

/** Requests whose 401 is an expected answer, not "your session ended". */
const QUIET_401 = ['/api/me', '/api/auth/login']

export function readCookie(name: string): string | null {
  const match = document.cookie.split('; ').find((pair) => pair.startsWith(`${name}=`))
  return match ? decodeURIComponent(match.slice(name.length + 1)) : null
}

const UNSAFE_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE'])

/**
 * ADR-003: every state-changing request sends the XSRF-TOKEN cookie back as a header. The cookie
 * is set by the server on GET /api/me, which the app calls on start (CSRF bootstrap).
 */
const csrf: Middleware = {
  onRequest({ request }) {
    if (UNSAFE_METHODS.has(request.method)) {
      const token = readCookie('XSRF-TOKEN')
      if (token) {
        request.headers.set('X-XSRF-TOKEN', token)
      }
    }
    return request
  },
}

const sessionWatch: Middleware = {
  async onResponse({ request, response }) {
    const path = new URL(request.url).pathname
    if (response.status === 401 && !QUIET_401.includes(path)) {
      listeners.forEach((listener) => listener('SESSION_ENDED'))
    }
    if (response.status === 403) {
      const code = await response
        .clone()
        .json()
        .then((body: Partial<Problem>) => body.code)
        .catch(() => undefined)
      if (code === 'PASSWORD_CHANGE_REQUIRED') {
        listeners.forEach((listener) => listener('PASSWORD_CHANGE_REQUIRED'))
      }
    }
    return response
  },
}

/**
 * Typed client generated from api/openapi.yaml (paths are relative to /api). Same origin as the
 * SPA (ADR-002), so the session cookie goes along automatically. `fetch` is looked up per call so
 * tests can stub it.
 */
export const api = createClient<paths>({
  baseUrl: `${window.location.origin}/api`,
  credentials: 'same-origin',
  fetch: (request: Request) => globalThis.fetch(request),
})
api.use(csrf, sessionWatch)

/** Returns the data of a successful answer, or throws an {@link ApiError}. */
export async function unwrap<T>(
  call: Promise<{ data?: T; error?: unknown; response: Response }>,
): Promise<T> {
  const { data, error, response } = await call
  if (!response.ok) {
    throw new ApiError(
      response.status,
      (error ?? {}) as Partial<Problem>,
      response.headers.get('Retry-After'),
    )
  }
  return data as T
}
