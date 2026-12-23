import { expect, type Page } from '@playwright/test'

/** The demo accounts of the seed (spec F5 §6); the password comes from the environment. */
export const UPLOADER = 'uploader@demo.reporthub.dev'

export function password(): string {
  const value = process.env.E2E_PASSWORD
  if (!value) {
    throw new Error('Set E2E_PASSWORD to the DEMO_PASSWORD the app was started with.')
  }
  return value
}

export async function signIn(page: Page, email: string): Promise<void> {
  await page.goto('/sign-in')
  await page.getByLabel('Email').fill(email)
  await page.getByLabel('Password').fill(password())
  // exact: the demo banner also has "Sign in as …" buttons (H3)
  await page.getByRole('button', { name: 'Sign in', exact: true }).click()
  await expect(page).not.toHaveURL(/sign-in/)
}

/** "2026-11" for the month before now in Cairo (the company time zone of the demo). */
export function lastMonth(): string {
  const now = new Date(new Date().toLocaleString('en-US', { timeZone: 'Africa/Cairo' }))
  const d = new Date(now.getFullYear(), now.getMonth() - 1, 1)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`
}

/** A Climate CSV for one month: every day at the given temperature (rows are valid otherwise). */
export function climateCsv(month: string, temperature: string, days = 10): string {
  const lines = ['Date,Temperature (°C),Humidity (%)']
  for (let day = 1; day <= days; day++) {
    lines.push(`${month}-${String(day).padStart(2, '0')},${temperature},50`)
  }
  return lines.join('\n') + '\n'
}
