import { fileURLToPath } from 'node:url'
import type { Page } from '@playwright/test'
import { climateCsv } from '../e2e/support'

export type Lang = 'en' | 'ar'

export const VIEWER = 'viewer@demo.reporthub.dev'

/** Generated files that are not committed (PDFs, video). */
export const OUT = fileURLToPath(new URL('../test-results/showcase-files/', import.meta.url))

export async function useLanguage(page: Page, lang: Lang): Promise<void> {
  await page.addInitScript((l) => localStorage.setItem('reporthub.locale', l), lang)
}

/** Fonts loaded and chart animations finished. */
export async function settled(page: Page): Promise<void> {
  await page.waitForLoadState('networkidle')
  await page.evaluate(() => document.fonts.ready)
  await page.waitForTimeout(1200)
}

/** Two mistakes a supervisor really makes: text in a number column, a date from another month. */
export function badCsv(month: string): string {
  return climateCsv(month, '22.5')
    .replace(`${month}-02,22.5`, `${month}-02,hot`)
    .replace(`${month}-03,22.5`, '2020-01-03,22.5')
}
