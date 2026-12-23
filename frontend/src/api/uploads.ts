import { ApiError, api, readCookie, reportAnswer, unwrap, type Problem } from './client'
import type { components } from './schema'

export type Upload = components['schemas']['Upload']
export type UploadResult = components['schemas']['UploadResult']
export type UploadPage = components['schemas']['UploadPage']
export type Alert = components['schemas']['Alert']

export interface UploadQuery {
  siteId?: number
  templateId?: number
  month?: string
  page?: number
  size?: number
  sort?: string
}

/** Progress of one upload: bytes on the way, then the server's check (spec F4 D-10). */
export type UploadPhase = { phase: 'sending'; percent: number } | { phase: 'checking' }

/** Uploads (contract tag `uploads`). */
export const uploadsApi = {
  list: (query: UploadQuery) => unwrap(api.GET('/uploads', { params: { query } })),
  history: (uploadId: number) =>
    unwrap(api.GET('/uploads/{uploadId}/history', { params: { path: { uploadId } } })),

  /**
   * POST /api/uploads as multipart/form-data. XMLHttpRequest, not fetch: only it reports upload
   * progress. Same rules as the typed client: CSRF header from the cookie (ADR-003), same-origin
   * cookies, session events, errors as {@link ApiError} (a failed connection is a TypeError).
   */
  send(
    form: { siteId: number; templateId: number; month: string; file: File },
    onProgress: (phase: UploadPhase) => void,
  ): Promise<UploadResult> {
    const body = new FormData()
    body.append('siteId', String(form.siteId))
    body.append('templateId', String(form.templateId))
    body.append('month', form.month)
    body.append('file', form.file)
    return new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest()
      xhr.open('POST', `${window.location.origin}/api/uploads`)
      xhr.withCredentials = false // same origin: cookies go along anyway
      xhr.setRequestHeader('Accept', 'application/json')
      const token = readCookie('XSRF-TOKEN')
      if (token) {
        xhr.setRequestHeader('X-XSRF-TOKEN', token)
      }
      xhr.upload.onprogress = (event) => {
        if (event.lengthComputable && event.total > 0) {
          onProgress({ phase: 'sending', percent: Math.round((event.loaded / event.total) * 100) })
        }
      }
      xhr.upload.onload = () => onProgress({ phase: 'checking' })
      xhr.onerror = () => reject(new TypeError('Network error'))
      xhr.onload = () => {
        let parsed: unknown = {}
        try {
          parsed = xhr.responseText ? JSON.parse(xhr.responseText) : {}
        } catch {
          parsed = {}
        }
        if (xhr.status >= 200 && xhr.status < 300) {
          resolve(parsed as UploadResult)
          return
        }
        const problem = parsed as Partial<Problem>
        reportAnswer(xhr.status, problem.code)
        reject(new ApiError(xhr.status, problem, xhr.getResponseHeader('Retry-After')))
      }
      xhr.send(body)
    })
  },
}
