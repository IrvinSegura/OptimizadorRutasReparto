import { describe, expect, it } from 'vitest'
import { initials } from './App'

describe('initials', () => {
  it('takes the first letter of the first two words', () => {
    expect(initials('Distribuidora Demo')).toBe('DD')
  })

  it('takes two letters of a single word', () => {
    expect(initials('lácteos')).toBe('LÁ')
  })

  it('skips punctuation and extra spaces', () => {
    expect(initials('  "El  Sol"  S.A. ')).toBe('ES')
  })

  it('has a mark even without a name', () => {
    expect(initials('')).toBe('·')
  })
})
