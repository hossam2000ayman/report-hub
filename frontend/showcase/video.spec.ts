import { readFile } from 'node:fs/promises'
import { expect, test, type Page } from '@playwright/test'
import { climateCsv, lastMonth, signIn, UPLOADER } from '../e2e/support'
import { badCsv, OUT, settled, VIEWER } from './support'

const size = { width: 1280, height: 720 }
test.use({ video: { mode: 'on', size }, viewport: size })

/** A caption bar over the page; the video has no voice. */
async function caption(page: Page, text: string, ms: number): Promise<void> {
  await page.evaluate((t) => {
    document.getElementById('showcase-caption')?.remove()
    const bar = document.createElement('div')
    bar.id = 'showcase-caption'
    bar.dir = 'ltr'
    bar.textContent = t
    bar.style.cssText =
      'position:fixed;inset:auto 0 0 0;z-index:99999;padding:14px 24px;text-align:center;' +
      'background:rgba(15,23,42,.92);color:#fff;font:600 22px/1.35 system-ui,sans-serif'
    document.body.append(bar)
  }, text)
  await page.waitForTimeout(ms)
}

/** A full-screen slide: the title, the report page and the end card. */
async function slide(page: Page, html: string, ms: number): Promise<void> {
  await page.setContent(
    `<body style="margin:0;height:100vh;display:grid;place-content:center;justify-items:center;gap:14px;
      background:#0f172a;color:#fff;font:400 26px/1.4 system-ui,sans-serif;text-align:center">${html}</body>`,
  )
  await page.waitForTimeout(ms)
}

test('demo video @video', async ({ page }) => {
  const month = lastMonth()
  const send = async (csv: string) => {
    await page.getByTestId('file-input').setInputFiles({
      name: `wh-03-${month}.csv`,
      mimeType: 'text/csv',
      buffer: Buffer.from(csv),
    })
    await page.waitForTimeout(1200)
    await page.getByTestId('send').click()
  }

  await slide(
    page,
    '<b style="font-size:60px">ReportHub</b>From monthly Excel files to a live dashboard and PDF reports',
    3500,
  )

  await page.goto('/sign-in')
  await settled(page)
  await caption(page, 'Each site supervisor signs in and sees only their own site', 3500)
  await signIn(page, UPLOADER)
  await page.goto('/upload')
  await settled(page)
  await caption(page, 'They upload the monthly Excel or CSV file', 3000)

  await send(badCsv(month))
  await expect(page.getByTestId('error-problem').first()).toBeVisible()
  await page.getByTestId('errors').scrollIntoViewIfNeeded()
  await caption(page, 'A file with mistakes is refused: every error is listed with its row', 6000)
  await caption(page, 'All or nothing: no half-correct data is ever saved', 4000)

  await page.reload()
  await settled(page)
  await caption(page, 'The corrected file goes in', 1500)
  await send(climateCsv(month, '34.2'))
  await expect(page.getByTestId('accepted')).toBeVisible()
  await page.getByTestId('alert').first().evaluate((el) => el.scrollIntoView({ block: 'center' }))
  await caption(page, 'Accepted, and temperatures over the limit raise alerts at once', 5500)

  await page.context().clearCookies()
  await signIn(page, VIEWER)
  await page.goto('/')
  await settled(page)
  await caption(page, 'Managers see KPIs for all 13 warehouses', 5000)
  await page.getByTestId('trend').scrollIntoViewIfNeeded()
  await caption(page, 'Trends and a comparison by site', 5500)

  await page.evaluate(() => {
    localStorage.setItem('reporthub.locale', 'ar')
    scrollTo(0, 0)
  })
  await page.reload()
  await settled(page)
  await caption(page, 'Everything also works in Arabic, right to left', 5500)

  await page.getByTestId('export-pdf').click()
  await expect(page).toHaveURL(/\/reports\?/)
  await settled(page)
  await caption(page, 'One click makes the management report', 3000)
  const download = page.waitForEvent('download')
  await page.getByTestId('generate').click()
  await download
  await expect(page.getByTestId('done')).toBeVisible()
  await page.waitForTimeout(1500)

  // page 1 of the report the @shots run downloaded, converted to PNG
  const pdfPage = (await readFile(`${OUT}report-ar-1.png`)).toString('base64')
  await slide(page, `<img src="data:image/png;base64,${pdfPage}" style="height:640px">`, 100)
  await caption(page, 'The PDF report, in Arabic or English', 6000)

  await slide(
    page,
    '<b style="font-size:48px">ReportHub</b>Java 25 · Spring Boot 4 · Vue 3 · PostgreSQL · Docker',
    4000,
  )
})
