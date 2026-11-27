import { describe, expect, it } from 'vitest'
import { BRAND_PRESETS, contrast, normalizeHex, textOn } from './brand'

describe('normalizeHex', () => {
  it('accepts six digits with or without the hash, in any case', () => {
    expect(normalizeHex('#0F7A3D')).toBe('#0f7a3d')
    expect(normalizeHex(' 0f7a3d ')).toBe('#0f7a3d')
  })

  it('rejects anything else', () => {
    expect(normalizeHex('#fff')).toBeNull()
    expect(normalizeHex('red')).toBeNull()
    expect(normalizeHex('#0f7a3g')).toBeNull()
  })
})

describe('contrast', () => {
  it('is 21 between black and white and 1 for the same color', () => {
    expect(contrast('#000000', '#ffffff')).toBeCloseTo(21)
    expect(contrast('#1a56db', '#1a56db')).toBeCloseTo(1)
  })
})

describe('textOn', () => {
  it('puts white on dark colors and dark text on light ones', () => {
    expect(textOn('#1a56db')).toBe('#ffffff')
    expect(textOn('#fde047')).toBe('#0f172a')
  })

  it('keeps every preset readable with white text', () => {
    for (const preset of BRAND_PRESETS) {
      expect(contrast(preset.color, textOn(preset.color)), preset.name).toBeGreaterThanOrEqual(4.5)
    }
  })
})
