import AxeBuilder from '@axe-core/playwright'
import { expect, type Page, type TestInfo } from '@playwright/test'

/** A common Android phone; the driver app and the tracking page are used on screens this size. */
export const PHONE = { width: 360, height: 780 }

interface SquashedHeading {
  text: string
  width: number
  lines: number
}

/**
 * Looks at a phone-sized screen the way a person would: takes a screenshot for the report and fails when the page
 * scrolls sideways or a heading is squeezed into a narrow column (one or two words per line), the kind of layout bug
 * unit tests cannot see.
 */
export async function checkPhoneLayout(page: Page, testInfo: TestInfo, name: string): Promise<void> {
  // Fonts and lazy images change the layout; measure what the person ends up seeing
  await page.evaluate(() => document.fonts.ready)
  await testInfo.attach(`${name}.png`, { body: await page.screenshot({ fullPage: true }), contentType: 'image/png' })

  const overflow = await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth)
  expect(overflow, `${name}: the page scrolls ${overflow}px sideways`).toBeLessThanOrEqual(1)

  const squashed = await page.evaluate((): SquashedHeading[] => {
    const viewport = document.documentElement.clientWidth
    return [...document.querySelectorAll<HTMLElement>('h1, h2')]
      .filter((heading) => heading.offsetParent !== null && heading.textContent?.trim())
      .map((heading) => {
        const style = getComputedStyle(heading)
        const fontSize = parseFloat(style.fontSize)
        const lineHeight = style.lineHeight === 'normal' ? fontSize * 1.2 : parseFloat(style.lineHeight)
        const box = heading.getBoundingClientRect()
        const text = heading.textContent!.trim().replace(/\s+/g, ' ')
        return { text, width: Math.round(box.width), lines: Math.round(box.height / lineHeight), words: text.split(' ').length }
      })
      .filter(({ width, lines, words }) => {
        // A short heading on one line is fine however narrow. It is squashed when it wraps inside less than half
        // the phone, or wraps so much that most lines hold a single word
        const narrowAndWrapped = lines >= 2 && width < viewport / 2
        const shredded = lines >= 3 && lines >= words * 0.6
        return narrowAndWrapped || shredded
      })
      .map(({ text, width, lines }) => ({ text, width, lines }))
  })
  expect(squashed, `${name}: squashed headings`).toEqual([])
}

/**
 * The accessibility problems axe finds on the screen, failing on the serious and critical ones (missing labels, text
 * without contrast, buttons without a name). Minor ones go to the report without failing the test.
 */
export async function checkAccessibility(page: Page, testInfo: TestInfo, name: string): Promise<void> {
  const results = await new AxeBuilder({ page })
    .withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa'])
    // MapLibre draws its own canvas and controls; the map is not this project's markup
    .exclude('.maplibregl-map')
    .analyze()
  await testInfo.attach(`${name}-axe.json`, {
    body: JSON.stringify(results.violations, null, 2),
    contentType: 'application/json',
  })
  const blocking = results.violations
    .filter((violation) => violation.impact === 'serious' || violation.impact === 'critical')
    .map((violation) => `${violation.id} (${violation.impact}): ${violation.help} → ${violation.nodes
      .slice(0, 3)
      .map((node) => node.target.join(' '))
      .join(', ')}`)
  expect(blocking, `${name}: accessibility problems`).toEqual([])
}
