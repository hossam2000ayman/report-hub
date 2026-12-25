import { defineConfig } from '@playwright/test'
import { fileURLToPath } from 'node:url'

/**
 * S1: screenshots, sample files and the demo video for the README and the portfolio. Run on demand,
 * never in CI; it uploads files, so reset the demo data afterwards (docs/runbook.md).
 *   E2E_BASE_URL=... E2E_PASSWORD=... pnpm -C frontend showcase --grep @shots   (then @video)
 */
export default defineConfig({
  testDir: '.',
  outputDir: fileURLToPath(new URL('../test-results/showcase', import.meta.url)),
  timeout: 240_000,
  expect: { timeout: 20_000 },
  workers: 1, // every flow uploads to the same demo site
  reporter: 'list',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://127.0.0.1:8089',
    channel: 'chrome',
    testIdAttribute: 'data-test',
    acceptDownloads: true,
    locale: 'en-GB',
    timezoneId: 'Africa/Cairo',
    viewport: { width: 1280, height: 720 },
  },
})
