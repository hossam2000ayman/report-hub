import { defineConfig } from '@playwright/test'

/**
 * H2 end-to-end tests against the real one-deployable app (Vue built into the Boot jar, T0.3)
 * running the demo profile with its seeded data (ADR-009). Start it first, e.g.
 *   APP_PROFILE=demo DEMO_PASSWORD=... docker compose -f infra/docker-compose.yml --profile app up --build
 * then:  E2E_PASSWORD=... pnpm -C frontend e2e
 * Uses the installed Google Chrome (no browser download); GitHub's runners have it too.
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 60_000,
  expect: { timeout: 15_000 },
  fullyParallel: false, // both flows upload to the same demo site
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [['list'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: process.env.E2E_BASE_URL ?? 'http://localhost:8080',
    channel: 'chrome',
    testIdAttribute: 'data-test', // the attribute our components and Vitest tests use
    acceptDownloads: true,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    locale: 'en-GB',
    timezoneId: 'Africa/Cairo',
  },
})
