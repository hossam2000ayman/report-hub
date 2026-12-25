import { mkdir, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import { expect, test, type Page } from '@playwright/test'
import { climateCsv, lastMonth, signIn, UPLOADER } from '../e2e/support'
import { badCsv, OUT, settled, useLanguage, VIEWER, type Lang } from './support'

const IMAGES = fileURLToPath(new URL('../../docs/images/', import.meta.url))

const shot = (page: Page, name: string, fullPage = false) =>
  page.screenshot({ path: `${IMAGES}${name}.png`, fullPage, animations: 'disabled' })

test.beforeAll(async () => {
  await mkdir(IMAGES, { recursive: true })
  await mkdir(OUT, { recursive: true })
})

for (const lang of ['en', 'ar'] as Lang[]) {
  test(`screenshots ${lang} @shots`, async ({ page }) => {
    const month = lastMonth()
    await useLanguage(page, lang)

    await page.goto('/sign-in')
    await expect(page.getByTestId('demo-viewer')).toBeVisible()
    await settled(page)
    await shot(page, `sign-in-${lang}`)

    // the viewer sees all 13 warehouses
    await signIn(page, VIEWER, lang)
    await page.goto('/')
    await expect(page.getByTestId('trend').locator('canvas, svg').first()).toBeVisible()
    await settled(page)
    await shot(page, `dashboard-${lang}`, true)

    await page.getByTestId('export-pdf').click()
    await expect(page).toHaveURL(/\/reports\?/)
    await settled(page)
    await shot(page, `report-form-${lang}`)
    const download = page.waitForEvent('download')
    await page.getByTestId('generate').click()
    await (await download).saveAs(`${OUT}report-${lang}.pdf`)

    await page.context().clearCookies()
    await signIn(page, UPLOADER, lang)
    await page.goto('/upload')
    const send = async (name: string, csv: string) => {
      await page.getByTestId('file-input').setInputFiles({
        name,
        mimeType: 'text/csv',
        buffer: Buffer.from(csv),
      })
      await page.getByTestId('send').click()
    }
    await send(`wh-03-${month}.csv`, badCsv(month))
    await expect(page.getByTestId('error-problem').first()).toBeVisible()
    await settled(page)
    await shot(page, `upload-errors-${lang}`, true)

    await page.reload()
    const good = climateCsv(month, '34.2')
    await writeFile(`${OUT}sample-upload.csv`, good)
    await send(`wh-03-${month}.csv`, good)
    await expect(page.getByTestId('accepted')).toBeVisible()
    await settled(page)
    await shot(page, `upload-accepted-${lang}`, true)
  })
}
