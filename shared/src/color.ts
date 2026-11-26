// Brand colors: the panel lets the organization pick one, the tracking page wears it. Both must agree on what
// reads well on top of it.

const HEX = /^#?([0-9a-f]{6})$/i

/** The near-black the apps write text in. */
export const DARK_TEXT = '#0f172a'

/** "#0F7A3D", "0f7a3d" → "#0f7a3d"; null when it is not a six-digit hex color. */
export function normalizeHex(value: string): string | null {
  const match = HEX.exec(value.trim())
  return match ? `#${match[1].toLowerCase()}` : null
}

function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map((index) => {
    const channel = parseInt(hex.slice(index, index + 2), 16) / 255
    return channel <= 0.03928 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4
  })
  return 0.2126 * r + 0.7152 * g + 0.0722 * b
}

/** WCAG contrast ratio between two hex colors, from 1 to 21. */
export function contrast(a: string, b: string): number {
  const [light, dark] = [luminance(a), luminance(b)].sort((x, y) => y - x)
  return (light + 0.05) / (dark + 0.05)
}

/** White or near-black, whichever reads better on the color. */
export function textOn(color: string): string {
  return contrast(color, '#ffffff') >= contrast(color, DARK_TEXT) ? '#ffffff' : DARK_TEXT
}
