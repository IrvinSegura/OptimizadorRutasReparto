import { expect, type Browser, type Page } from '@playwright/test'
import { PASSWORD, type Organization } from './api'
import { PHONE } from './checks'
import { PANEL_URL, TIME_ZONE } from './env'

/** Signs in to the panel as the organization's owner. */
export async function signIn(page: Page, org: Organization): Promise<void> {
  await page.goto(`${PANEL_URL}/entrar`)
  await page.getByLabel('Correo').fill(org.email)
  await page.getByRole('textbox', { name: 'Contraseña' }).fill(PASSWORD)
  await page.getByRole('button', { name: 'Entrar' }).click()
  await expect(page).toHaveURL(/\/inicio/)
}

/** A phone at the first store with GPS allowed: the driver's, or the customer's opening their link. */
export function phone(browser: Browser) {
  return browser.newContext({
    viewport: PHONE,
    isMobile: true,
    hasTouch: true,
    locale: 'es-MX',
    timezoneId: TIME_ZONE,
    permissions: ['geolocation'],
    geolocation: { latitude: 25.6866, longitude: -100.3161, accuracy: 8 },
  })
}
