import type { ThresholdInput } from '@/api/dashboard'

export type Direction = ThresholdInput['direction']

/**
 * Spec F7 D-2, checked in the browser before saving (the server checks again): ABOVE needs
 * warning < critical, BELOW needs warning > critical; equal values are refused.
 */
export function orderProblem(
  direction: Direction,
  warning: number | null | undefined,
  critical: number | null | undefined,
): 'REQUIRED' | 'WRONG_ORDER' | null {
  if (warning == null || critical == null) {
    return 'REQUIRED'
  }
  const ordered = direction === 'ABOVE' ? warning < critical : warning > critical
  return ordered ? null : 'WRONG_ORDER'
}

/** "≥" for too-high limits, "≤" for too-low ones; inclusive both ways (BR-06). */
export function comparator(direction: Direction): string {
  return direction === 'ABOVE' ? '≥' : '≤'
}
