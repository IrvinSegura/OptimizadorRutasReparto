import { defineConfig, devices } from '@playwright/test'
import { API_URL, DRIVER_URL, PANEL_URL, TIME_ZONE, TRACKING_URL } from './support/env'

// End-to-end flows across the three apps against the isolated load-test stack (API on 8090):
//   loadtest/run.sh up
//   npm test --workspace e2e
const server = (workspace: string, url: string, extra: Record<string, string> = {}) => ({
  command: `npm run dev --workspace ${workspace} -- --port ${new URL(url).port} --strictPort`,
  cwd: '..',
  url,
  env: { API_URL, ...extra },
  reuseExistingServer: !process.env.CI,
  timeout: 120_000,
})

export default defineConfig({
  testDir: './tests',
  // Each flow registers its own organization, but they all load the same backend and optimizer
  fullyParallel: false,
  workers: 1,
  retries: process.env.CI ? 1 : 0,
  timeout: 180_000,
  expect: { timeout: 15_000 },
  forbidOnly: Boolean(process.env.CI),
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    ...devices['Desktop Chrome'],
    locale: 'es-MX',
    timezoneId: TIME_ZONE,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [{ name: 'chromium' }],
  webServer: [
    // The panel's "Vincular un teléfono" builds the activation link with the driver app's address
    server('panel', PANEL_URL, { VITE_DRIVER_APP_URL: DRIVER_URL }),
    server('driver-app', DRIVER_URL),
    server('tracking-page', TRACKING_URL),
  ],
})
