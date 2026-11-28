import { contrast, textOn } from '@shared'
import type { CSSProperties } from 'react'

export { contrast, textOn }

// The surfaces text sits on in each theme (see --surface in styles.css)
const LIGHT_SURFACE = '#ffffff'
const DARK_SURFACE = '#111a2b'

const HEX = /^#[0-9a-f]{6}$/i

/**
 * The page's accent variables in the organization's color. Buttons and highlights take the color as it is, with
 * white or dark text on top; text drawn in the color moves toward the page's text color when the color alone would
 * be too faint on this theme's background (a navy brand in dark mode, a yellow one in light mode).
 */
export function brandStyle(color: string | null, dark: boolean): CSSProperties | undefined {
  if (!color || !HEX.test(color)) {
    return undefined
  }
  const surface = dark ? DARK_SURFACE : LIGHT_SURFACE
  const ink = contrast(color, surface) >= 4.5 ? color : `color-mix(in srgb, ${color} 45%, var(--text))`
  return {
    '--accent': color,
    '--accent-hover': `color-mix(in srgb, ${color} 86%, ${dark ? '#ffffff' : '#000000'})`,
    '--accent-text': textOn(color),
    '--accent-soft': `color-mix(in srgb, ${color} ${dark ? 18 : 10}%, transparent)`,
    '--accent-ink': ink,
  } as CSSProperties
}

/** The logo link without its signature: the same file keeps the same identity when the page signs it again. */
export function logoIdentity(url: string | null): string | null {
  if (!url) {
    return null
  }
  try {
    const parsed = new URL(url)
    return parsed.origin + parsed.pathname
  } catch {
    return url
  }
}
