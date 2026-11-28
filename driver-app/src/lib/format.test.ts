import { describe, expect, it } from 'vitest'
import { odometerDigits, parseCents } from './format'

describe('parseCents', () => {
  it('reads the ways a driver writes an amount', () => {
    expect(parseCents('1250')).toBe(125_000)
    expect(parseCents('1250.5')).toBe(125_050)
    expect(parseCents('1,250.50')).toBe(125_050)
    expect(parseCents('1.250,50')).toBe(125_050)
    expect(parseCents('$ 1 250')).toBe(125_000)
    expect(parseCents('1,250')).toBe(125_000)
    expect(parseCents('0')).toBe(0)
  })

  it('refuses what is not an amount instead of saving zero', () => {
    expect(parseCents('')).toBeNull()
    expect(parseCents('-50')).toBeNull()
    expect(parseCents('abc')).toBeNull()
    expect(parseCents('12a')).toBeNull()
  })
})

describe('odometerDigits', () => {
  it('keeps at most seven digits', () => {
    expect(odometerDigits('48 390 km')).toBe('48390')
    expect(odometerDigits('123456789')).toBe('1234567')
  })
})
