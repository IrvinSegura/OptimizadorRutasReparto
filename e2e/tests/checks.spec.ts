import { expect, test } from '@playwright/test'
import { checkPhoneLayout, PHONE } from '../support/checks'

// The phone-layout check guards every flow; these make sure it still catches what it is there for, so a change to it
// cannot quietly turn it into a check that always passes.

test.use({ viewport: PHONE })

const card = (heading: string, aside: string) => `
  <style>
    body { margin: 0; font: 16px/1.4 sans-serif }
    .hero { display: flex; gap: 14px; padding: 16px; align-items: center }
    .hero > div { flex: 1 1 0; min-width: 0 }
    h1 { margin: 0; font-size: 22px; line-height: 1.25 }
    .aside { flex-shrink: 0; white-space: nowrap }
  </style>
  <section class="hero">
    <span style="width:46px;height:46px;flex-shrink:0;background:#ddd"></span>
    <div><h1>${heading}</h1></div>
    ${aside}
  </section>`

test('aprueba un título que cabe', async ({ page }, testInfo) => {
  await page.setContent(card('¡Vamos hacia ti!', '<span class="aside">15:08</span>'))
  await checkPhoneLayout(page, testInfo, 'cabe')
})

test('detecta un título aplastado por lo que tiene al lado', async ({ page }, testInfo) => {
  // What the tracking page did on a phone: the estimate beside the headline left it about 100px
  await page.setContent(card('¡Vamos hacia ti!', '<span class="aside" style="width:150px;white-space:normal">LLEGA CERCA DE 15:08</span>'))
  await expect(checkPhoneLayout(page, testInfo, 'aplastado')).rejects.toThrow(/squashed headings/)
})

test('detecta una página que se desplaza de lado', async ({ page }, testInfo) => {
  await page.setContent(`<div style="width:${PHONE.width + 80}px">Tabla demasiado ancha</div>`)
  await expect(checkPhoneLayout(page, testInfo, 'desborde')).rejects.toThrow(/scrolls \d+px sideways/)
})
