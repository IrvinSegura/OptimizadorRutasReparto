import { expect, test } from '@playwright/test'
import { createOrganization, PIN, route, storeLink, until } from '../support/api'
import { phone, signIn } from '../support/browsers'
import { checkAccessibility, checkPhoneLayout } from '../support/checks'
import { DRIVER_URL, PANEL_URL, TRACKING_URL } from '../support/env'

// The whole day of one delivery, across the three apps: the office plans and publishes in the panel and links the
// driver's phone, the driver activates the app and delivers, and the customer sees it delivered on their page.

test('el despacho publica, el chofer activa su teléfono y entrega, y el cliente ve «Entregado»', async ({
  page,
  browser,
}, testInfo) => {
  const org = await createOrganization('entrega')

  await test.step('el despacho planea y publica el día en el panel', async () => {
    await signIn(page, org)
    await page.goto(`${PANEL_URL}/planes?fecha=${org.date}`)
    await page.getByRole('button', { name: 'Nuevo escenario' }).click()
    const dialog = page.getByRole('dialog')
    await dialog.getByLabel('Tiempo para optimizar (s)').fill('5')
    await dialog.getByRole('button', { name: 'Crear escenario' }).click()
    await expect(page).toHaveURL(/\/planes\/[0-9a-f-]{36}/)

    await page.getByRole('button', { name: 'Optimizar', exact: true }).click()
    // The optimizer runs up to the 5 s limit; the button appears once there is a plan to publish
    const publish = page.getByRole('button', { name: 'Publicar', exact: true })
    await expect(publish).toBeVisible({ timeout: 60_000 })
    await publish.click()
    await page.getByRole('dialog').getByRole('button', { name: /^Publicar/ }).click()
    await route(org)
  })

  let link = ''
  await test.step('el despacho vincula el teléfono del chofer', async () => {
    await page.goto(`${PANEL_URL}/flota?vista=choferes`)
    await page.getByRole('row', { name: new RegExp(org.driverName) }).getByRole('button', { name: 'Teléfonos' }).click()
    await page.getByRole('button', { name: 'Vincular un teléfono' }).click()
    link = (await page.locator('.device-link').textContent())!.trim()
    expect(link).toContain(`${DRIVER_URL}/?token=`)
  })

  const driverContext = await phone(browser)
  const driver = await driverContext.newPage()
  const delivered = { name: '', code: '' }

  await test.step('el chofer activa la app con su PIN', async () => {
    await driver.goto(link)
    await expect(driver.getByRole('heading', { name: /Activa tu teléfono/ })).toBeVisible()
    await checkPhoneLayout(driver, testInfo, 'chofer-activar')
    await checkAccessibility(driver, testInfo, 'chofer-activar')
    await driver.getByLabel('Elige un PIN').fill(PIN)
    await driver.getByLabel('Repite el PIN').fill(PIN)
    await driver.getByRole('button', { name: 'Activar' }).click()
    await expect(driver.getByRole('heading', { name: org.vehicleName })).toBeVisible()
    await checkPhoneLayout(driver, testInfo, 'chofer-ruta')
    await checkAccessibility(driver, testInfo, 'chofer-ruta')
  })

  await test.step('el chofer sale y entrega la primera parada', async () => {
    await driver.getByRole('button', { name: 'Iniciar ruta' }).click()
    const first = driver.locator('button.stop-row').first()
    await expect(first).toBeVisible()
    await first.click()

    // The stop screen: the customer's name is the title, the one that got squashed on narrow phones
    const title = driver.getByRole('heading', { level: 1 })
    await expect(title).toBeVisible()
    delivered.name = (await title.textContent())!.trim()
    await checkPhoneLayout(driver, testInfo, 'chofer-parada')
    await checkAccessibility(driver, testInfo, 'chofer-parada')

    await driver.getByRole('button', { name: 'Llegué' }).click()
    await driver.getByRole('button', { name: 'Entregar', exact: true }).click()
    await expect(driver.getByRole('heading', { name: 'Registrar entrega' })).toBeVisible()
    await checkPhoneLayout(driver, testInfo, 'chofer-entrega')
    await checkAccessibility(driver, testInfo, 'chofer-entrega')
    await driver.getByLabel('Nombre de quien recibe').fill('María López')
    await driver.getByRole('button', { name: 'Guardar entrega' }).click()

    // The app saves offline first and sends in the background: the server must end up with the delivery
    await until(async () => {
      const current = await route(org)
      const stop = current.stops.find((found) => found.customerName === delivered.name)
      delivered.code = stop?.customerCode ?? ''
      return stop?.status === 'DELIVERED'
    }, 'the delivery to reach the server')
  })

  await test.step('el cliente ve su pedido entregado', async () => {
    const store = org.stores.find((found) => found.code === delivered.code)!
    const customer = await (await phone(browser)).newPage()
    await customer.goto(TRACKING_URL + (await storeLink(org, store)))
    await expect(customer.getByText(store.name)).toBeVisible()
    const visit = customer.getByRole('link', { name: /Entregado/ })
    await expect(visit).toBeVisible()
    await checkPhoneLayout(customer, testInfo, 'seguimiento-tienda')
    await checkAccessibility(customer, testInfo, 'seguimiento-tienda')

    await visit.click()
    await expect(customer.getByRole('heading', { name: 'Pedido entregado' })).toBeVisible()
    await expect(customer.getByText(/Entregado a las/)).toBeVisible()
    await checkPhoneLayout(customer, testInfo, 'seguimiento-entregado')
    await checkAccessibility(customer, testInfo, 'seguimiento-entregado')
  })

  await driverContext.close()
})
