export type HealthStatus = 'UP' | 'DOWN' | 'UNREACHABLE'

/**
 * Asks Spring Boot Actuator whether the backend is up. Actuator is not part of the business
 * contract (`api/openapi.yaml`), so this is the one call that uses plain `fetch`.
 */
export async function fetchHealth(): Promise<HealthStatus> {
  try {
    const response = await fetch('/actuator/health')
    const body: unknown = await response.json()
    const status = (body as { status?: unknown }).status
    return status === 'UP' ? 'UP' : 'DOWN'
  } catch {
    return 'UNREACHABLE'
  }
}
