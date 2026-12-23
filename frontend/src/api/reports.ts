import { ApiError, readCookie, reportAnswer, type Problem } from './client'
import type { components } from './schema'
import { fileNameFrom } from '@/utils/download'

export type ReportRequest = components['schemas']['ReportRequest']

/** Reports (contract tag `reports`): the answer is a PDF, so it is read as a blob. */
export const reportsApi = {
  /**
   * POST /api/reports with the CSRF header (ADR-003). fetch, not the typed client, because the
   * success body is binary; errors are problem+json like everywhere else.
   */
  async generate(body: ReportRequest): Promise<{ blob: Blob; fileName: string }> {
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      Accept: 'application/pdf, application/problem+json',
    }
    const token = readCookie('XSRF-TOKEN')
    if (token) headers['X-XSRF-TOKEN'] = token
    const response = await globalThis.fetch(
      new Request(`${window.location.origin}/api/reports`, {
        method: 'POST',
        credentials: 'same-origin',
        headers,
        body: JSON.stringify(body),
      }),
    )
    if (!response.ok) {
      const problem = (await response.json().catch(() => ({}))) as Partial<Problem>
      reportAnswer(response.status, problem.code)
      throw new ApiError(response.status, problem, response.headers.get('Retry-After'))
    }
    return {
      blob: await response.blob(),
      fileName: fileNameFrom(response.headers.get('Content-Disposition')),
    }
  },
}
