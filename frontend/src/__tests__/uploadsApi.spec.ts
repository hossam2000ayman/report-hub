import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiError, onSessionEvent } from '@/api/client'
import { uploadsApi, type UploadPhase } from '@/api/uploads'

/** A stand-in for the browser's XMLHttpRequest: records what was sent, answers on demand. */
class FakeXhr {
  static last: FakeXhr
  method = ''
  url = ''
  headers: Record<string, string> = {}
  body: FormData | null = null
  status = 0
  responseText = ''
  withCredentials = true
  responseHeaders: Record<string, string> = {}
  upload: { onprogress?: (e: ProgressEvent) => void; onload?: () => void } = {}
  onload?: () => void
  onerror?: () => void

  constructor() {
    FakeXhr.last = this
  }
  open(method: string, url: string) {
    this.method = method
    this.url = url
  }
  setRequestHeader(name: string, value: string) {
    this.headers[name] = value
  }
  getResponseHeader(name: string) {
    return this.responseHeaders[name] ?? null
  }
  send(body: FormData) {
    this.body = body
  }
  answer(status: number, body: unknown, headers: Record<string, string> = {}) {
    this.upload.onprogress?.({ lengthComputable: true, loaded: 50, total: 100 } as ProgressEvent)
    this.upload.onload?.()
    this.status = status
    this.responseText = JSON.stringify(body)
    this.responseHeaders = headers
    this.onload?.()
  }
}

const FORM = { siteId: 3, templateId: 10, month: '2026-10', file: new File(['a,b'], 'oct.csv') }

describe('uploadsApi.send', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
    document.cookie = 'XSRF-TOKEN=; max-age=0'
  })

  it('ADR-003: posts the form with the CSRF header and reports progress then checking', async () => {
    vi.stubGlobal('XMLHttpRequest', FakeXhr)
    document.cookie = 'XSRF-TOKEN=token-123'
    const phases: UploadPhase[] = []
    const sent = uploadsApi.send(FORM, (phase) => phases.push(phase))

    const xhr = FakeXhr.last
    expect(xhr.method).toBe('POST')
    expect(new URL(xhr.url).pathname).toBe('/api/uploads')
    expect(xhr.headers['X-XSRF-TOKEN']).toBe('token-123')
    const body = xhr.body!
    expect(body.get('siteId')).toBe('3')
    expect(body.get('month')).toBe('2026-10')
    expect((body.get('file') as File).name).toBe('oct.csv')

    xhr.answer(201, { upload: { id: 1 }, replacedPrevious: false, alerts: [] })
    await expect(sent).resolves.toMatchObject({ upload: { id: 1 } })
    expect(phases).toEqual([{ phase: 'sending', percent: 50 }, { phase: 'checking' }])
  })

  it('US-07: a 422 becomes an ApiError carrying every row error and the totals', async () => {
    vi.stubGlobal('XMLHttpRequest', FakeXhr)
    const sent = uploadsApi.send(FORM, () => {})
    FakeXhr.last.answer(422, {
      code: 'UPLOAD_VALIDATION_FAILED',
      errors: [
        { row: 15, column: 'Temperature (°C)', code: 'NOT_A_NUMBER', message: 'm', value: 'abc' },
      ],
      totalErrors: 1,
      truncated: false,
    })
    const error = (await sent.catch((e: unknown) => e)) as ApiError
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe('UPLOAD_VALIDATION_FAILED')
    expect(error.fieldErrors[0]).toMatchObject({ row: 15, value: 'abc' })
    expect(error.body.totalErrors).toBe(1)
  })

  it('a 401 ends the session like any other request; 503 keeps Retry-After', async () => {
    vi.stubGlobal('XMLHttpRequest', FakeXhr)
    const events: string[] = []
    const stop = onSessionEvent((event) => events.push(event))
    const first = uploadsApi.send(FORM, () => {})
    FakeXhr.last.answer(401, { code: 'NOT_AUTHENTICATED' })
    await first.catch(() => {})
    expect(events).toEqual(['SESSION_ENDED'])

    const second = uploadsApi.send(FORM, () => {})
    FakeXhr.last.answer(503, { code: 'SERVER_BUSY' }, { 'Retry-After': '10' })
    const busy = (await second.catch((e: unknown) => e)) as ApiError
    expect(busy.retryAfterSeconds).toBe(10)
    stop()
  })

  it('a dropped connection is a network error (TypeError), as with fetch', async () => {
    vi.stubGlobal('XMLHttpRequest', FakeXhr)
    const sent = uploadsApi.send(FORM, () => {})
    FakeXhr.last.onerror?.()
    await expect(sent).rejects.toBeInstanceOf(TypeError)
  })
})
