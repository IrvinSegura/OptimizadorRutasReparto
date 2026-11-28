import { describe, expect, it } from 'vitest'
import { brandStyle, contrast, logoIdentity, textOn } from './brand'

describe('textOn', () => {
  it('puts white on dark colors and dark text on light ones', () => {
    expect(textOn('#0f7a3d')).toBe('#ffffff')
    expect(textOn('#fde047')).toBe('#0f172a')
    expect(contrast('#fde047', textOn('#fde047'))).toBeGreaterThanOrEqual(4.5)
  })
})

describe('brandStyle', () => {
  it('keeps the platform look without a color', () => {
    expect(brandStyle(null, false)).toBeUndefined()
    expect(brandStyle('red', false)).toBeUndefined()
  })

  it('uses the color as is for text when it reads well on the background', () => {
    const style = brandStyle('#0f7a3d', false) as Record<string, string>
    expect(style['--accent']).toBe('#0f7a3d')
    expect(style['--accent-text']).toBe('#ffffff')
    expect(style['--accent-ink']).toBe('#0f7a3d')
  })

  it('moves text toward the page color when the brand would be too faint', () => {
    const style = brandStyle('#1f2937', true) as Record<string, string>
    expect(style['--accent']).toBe('#1f2937')
    expect(style['--accent-ink']).toContain('var(--text)')
  })
})

describe('logoIdentity', () => {
  it('ignores the signature so a signed-again link is the same logo', () => {
    const first = 'https://files.test/bucket/org/brand/logo-1.png?X-Amz-Signature=aaa&X-Amz-Date=1'
    const again = 'https://files.test/bucket/org/brand/logo-1.png?X-Amz-Signature=bbb&X-Amz-Date=2'
    expect(logoIdentity(first)).toBe(logoIdentity(again))
    expect(logoIdentity('https://files.test/bucket/org/brand/logo-2.png?x=1')).not.toBe(logoIdentity(first))
    expect(logoIdentity(null)).toBeNull()
  })
})
