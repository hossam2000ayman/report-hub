import { readFile } from 'node:fs/promises'
import { expect, test } from '@playwright/test'
import { climateCsv, lastMonth, signIn, UPLOADER } from './support'

/**
 * H2 (backlog): the two flows of the spec test plans, in a real browser against the real app.
 * The demo uploader has one site (WH-03) and one template (Climate), so both are preselected,
 * and the month defaults to last month.
 */

test('valid upload → dashboard shows the new value → PDF downloads', async ({ page }) => {
  const month = lastMonth()
  await signIn(page, UPLOADER)

  await page.goto('/upload')
  await expect(page.getByTestId('site')).toContainText('WH-03')
  await page.getByTestId('file-input').setInputFiles({
    name: `wh-03-${month}.csv`,
    mimeType: 'text/csv',
    buffer: Buffer.from(climateCsv(month, '41.5')),
  })
  await page.getByTestId('send').click()
  await expect(page.getByTestId('accepted')).toContainText('Accepted: 10 rows')
  // 41.5 °C is over the demo's critical limit (33 °C): the upload lists its alert (US-14)
  await expect(page.getByTestId('alert').first()).toContainText('Critical')

  // the uploader sees only WH-03, so the card for that month is exactly this upload
  await page.goto(`/?from=${month}&to=${month}`)
  const card = page.getByTestId('card').filter({ hasText: 'Avg temperature' })
  await expect(card.getByTestId('card-value')).toHaveText('41.5 °C')

  await page.getByTestId('export-pdf').click()
  await expect(page).toHaveURL(/\/reports\?/)
  const download = page.waitForEvent('download')
  await page.getByTestId('generate').click()
  const pdf = await download
  expect(pdf.suggestedFilename()).toBe(`report-climate-${month}-${month}-en.pdf`)
  const bytes = await readFile((await pdf.path())!)
  expect(bytes.subarray(0, 5).toString()).toBe('%PDF-')
  await expect(page.getByTestId('done')).toBeVisible()
})

test('invalid upload → every error listed, nothing saved', async ({ page }) => {
  const month = lastMonth()
  await signIn(page, UPLOADER)
  await page.goto('/upload')
  await expect(page.getByTestId('history')).toBeVisible()
  const versionsBefore = await page.getByTestId('history').locator('tbody tr').count()

  const bad = climateCsv(month, '22', 3)
    .replace(`${month}-02,22`, `${month}-02,hot`) // not a number
    .replace(`${month}-03,22`, `2020-01-03,22`) // outside the month (BR-10)
  await page.getByTestId('file-input').setInputFiles({
    name: 'bad.csv',
    mimeType: 'text/csv',
    buffer: Buffer.from(bad),
  })
  await page.getByTestId('send').click()

  await expect(page.getByTestId('rejection')).toBeVisible()
  const problems = page.getByTestId('error-problem')
  await expect(problems).toHaveCount(2)
  await expect(page.getByTestId('errors')).toContainText('hot')
  await expect(page.getByTestId('error-row')).toHaveText(['3', '4']) // file rows (header = 1)

  // BR-02: all or nothing; the month's versions are unchanged
  await page.reload()
  await expect(page.getByTestId('history')).toBeVisible()
  await expect(page.getByTestId('history').locator('tbody tr')).toHaveCount(versionsBefore)
})
