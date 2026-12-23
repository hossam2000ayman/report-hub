/** Months as `YYYY-MM` strings, like the API (BR-07). */

const MONTH = /^\d{4}-(0[1-9]|1[0-2])$/

export function isMonth(value: unknown): value is string {
  return typeof value === 'string' && MONTH.test(value)
}

/** The month a moment falls in, in the given time zone (the company's, BR-07). */
export function monthIn(date: Date, timeZone: string): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone,
    year: 'numeric',
    month: '2-digit',
  }).formatToParts(date)
  const year = parts.find((p) => p.type === 'year')?.value
  const mm = parts.find((p) => p.type === 'month')?.value
  return `${year}-${mm}`
}

export function addMonths(month: string, count: number): string {
  const [year, mm] = month.split('-').map(Number)
  const index = year! * 12 + (mm! - 1) + count
  return `${Math.floor(index / 12)}-${String((index % 12) + 1).padStart(2, '0')}`
}

/** Months from `from` to `to`, both included. */
export function monthsBetween(from: string, to: string): string[] {
  const months: string[] = []
  for (let m = from; m <= to; m = addMonths(m, 1)) {
    months.push(m)
  }
  return months
}

/** For month pickers: the 1st of the month, local time. */
export function monthToDate(month: string): Date {
  const [year, mm] = month.split('-').map(Number)
  return new Date(year!, mm! - 1, 1)
}

export function dateToMonth(date: Date): string {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}`
}
