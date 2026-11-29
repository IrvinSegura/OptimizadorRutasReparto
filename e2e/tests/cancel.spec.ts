import { expect, test } from '@playwright/test'
import { createOrganization, publishDay, route, startRoute, storeLink, until } from '../support/api'
import { phone, signIn } from '../support/browsers'
import { checkAccessibility, checkPhoneLayout } from '../support/checks'
import { PANEL_URL, TRACKING_URL } from '../support/env'

// The office takes a stop off a route that is already on the street. The customer's page must say the delivery was
// cancelled: with the truck on its way it used to read "Tu pedido va en camino", because the route's status won over
// the stop's.

test('el despacho cancela una parada con la ruta en la calle y el cliente ve «Cancelada»', async ({
  page,
  browser,
}, testInfo) => {
  const org = await createOrganization('cancelar')
  const published = await publishDay(org)
  await startRoute(org, published.id)
  const target = published.stops.find((stop) => stop.status === 'PENDING')!
  const store = org.stores.find((found) => found.code === target.customerCode)!
  const customer = await (await phone(browser)).newPage()
  const storePage = TRACKING_URL + (await storeLink(org, store))
  let deliveryPage = ''

  await test.step('el cliente ve su pedido en camino', async () => {
    await customer.goto(storePage)
    await expect(customer.getByText(store.name)).toBeVisible()
    await expect(customer.getByText('En camino y próximas')).toBeVisible()
    const visit = customer.getByRole('link', { name: /Por entregar/ })
    deliveryPage = TRACKING_URL + (await visit.getAttribute('href'))
    await visit.click()
    await expect(customer.getByRole('heading', { name: /va en camino|Vamos hacia ti/ })).toBeVisible()
    await checkPhoneLayout(customer, testInfo, 'seguimiento-en-camino')
    await checkAccessibility(customer, testInfo, 'seguimiento-en-camino')
  })

  await test.step('el despacho cancela la parada desde Monitoreo', async () => {
    await signIn(page, org)
    await page.goto(`${PANEL_URL}/monitoreo/rutas/${published.id}`)
    await page.locator('button.rp-stop', { hasText: target.customerName }).click()
    await page.getByRole('button', { name: 'Cancelar parada' }).click()
    const dialog = page.getByRole('dialog', { name: `Cancelar ${target.customerName}` })
    await dialog.getByLabel('Motivo').fill('El cliente pidió cambiar el pedido')
    await dialog.getByRole('button', { name: 'Cancelar parada' }).click()
    await expect(page.locator('button.rp-stop', { hasText: target.customerName }).getByText('Cancelada')).toBeVisible()
    await until(async () => {
      const current = await route(org)
      return current.stops.find((stop) => stop.id === target.id)?.status === 'CANCELLED'
    }, 'the stop to be cancelled')
  })

  await test.step('el cliente ve la entrega cancelada, no en camino', async () => {
    // The store's page leaves cancelled deliveries out: nothing is coming any more
    await customer.goto(storePage)
    await expect(customer.getByText(store.name)).toBeVisible()
    await expect(customer.getByText('En camino y próximas')).toHaveCount(0)
    await expect(customer.getByRole('link', { name: /Por entregar/ })).toHaveCount(0)

    // The link the customer already had says what happened
    await customer.goto(deliveryPage)
    await expect(customer.getByRole('heading', { name: 'Esta entrega se canceló' })).toBeVisible()
    await expect(customer.getByText('Tu pedido va en camino')).toHaveCount(0)
    await expect(customer.getByText('Cancelada', { exact: true })).toBeVisible()
    await checkPhoneLayout(customer, testInfo, 'seguimiento-cancelada')
    await checkAccessibility(customer, testInfo, 'seguimiento-cancelada')
  })
})
