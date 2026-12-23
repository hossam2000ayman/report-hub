import AxeBuilder from '@axe-core/playwright'
import { expect, test, type Page } from '@playwright/test'
import { lastMonth, signIn, UPLOADER } from './support'

/**
 * H4 accessibility pass: WCAG 2.1 A/AA rules (axe-core) on every main screen, in English and in
 * Arabic (right to left). Serious and critical problems fail the build; the rest is printed.
 */
const LANGS = ['en', 'ar'] as const

async function audit(page: Page, name: string) {
  await page.waitForLoadState('networkidle')
  const result = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    .exclude('#__vue-devtools-container__') // the dev server's DevTools overlay, not the app
    .analyze()
  const report = result.violations.map(
    (v) => `${v.impact} ${v.id}: ${v.help} (${v.nodes.length}) ${v.nodes[0]?.target.join(' ')}`,
  )
  if (report.length > 0) console.log(`[${name}]\n  ${report.join('\n  ')}`)
  const blocking = result.violations.filter((v) => v.impact === 'serious' || v.impact === 'critical')
  expect(blocking.map((v) => `${v.id}: ${v.nodes.map((n) => n.target.join(' ')).join(', ')}`), name).toEqual([])
}

for (const lang of LANGS) {
  test.describe(`accessibility (${lang})`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((l) => localStorage.setItem('reporthub.locale', l), lang)
    })

    test('sign-in', async ({ page }) => {
      await page.goto('/sign-in')
      await expect(page.locator('html')).toHaveAttribute('dir', lang === 'ar' ? 'rtl' : 'ltr')
      await audit(page, `${lang} sign-in`)
    })

    test('main screens', async ({ page }) => {
      await signIn(page, UPLOADER, lang)
      const month = lastMonth()
      for (const [name, path] of [
        ['dashboard', `/?from=${month}&to=${month}`],
        ['upload', '/upload'],
        ['templates', '/templates'],
        ['thresholds', '/thresholds'],
        ['reports', '/reports'],
      ] as const) {
        await page.goto(path)
        await audit(page, `${lang} ${name}`)
      }
    })
  })
}
