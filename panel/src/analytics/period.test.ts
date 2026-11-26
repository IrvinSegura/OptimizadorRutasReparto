import { describe, expect, it } from 'vitest'
import { daysIn, delay, niceTicks, percent, periodFrom, preset, presetOf } from './period'

describe('period', () => {
  it('builds the presets around a day', () => {
    expect(preset('7d', '2026-11-13')).toEqual({ from: '2026-11-07', to: '2026-11-13' })
    expect(preset('30d', '2026-11-13')).toEqual({ from: '2026-10-15', to: '2026-11-13' })
    expect(preset('month', '2026-11-13')).toEqual({ from: '2026-11-01', to: '2026-11-13' })
    expect(preset('last-month', '2026-11-13')).toEqual({ from: '2026-10-01', to: '2026-10-31' })
    expect(preset('last-month', '2026-01-05')).toEqual({ from: '2025-12-01', to: '2025-12-31' })
  })

  it('recognizes a preset and counts days both ends included', () => {
    expect(presetOf({ from: '2026-11-01', to: '2026-11-13' }, '2026-11-13')).toBe('month')
    expect(presetOf({ from: '2026-11-02', to: '2026-11-13' }, '2026-11-13')).toBeNull()
    expect(daysIn({ from: '2026-10-25', to: '2026-11-03' })).toBe(10)
  })

  it('reads the address bar, falling back to the last week and never past a quarter', () => {
    expect(periodFrom(new URLSearchParams(''), '2026-11-13')).toEqual({ from: '2026-11-07', to: '2026-11-13' })
    expect(periodFrom(new URLSearchParams('desde=2026-11-10&hasta=2026-11-01'), '2026-11-13')).toEqual({
      from: '2026-11-01',
      to: '2026-11-10',
    })
    const long = periodFrom(new URLSearchParams('desde=2026-01-01&hasta=2026-11-13'), '2026-11-13')
    expect(long.to).toBe('2026-11-13')
    expect(daysIn(long)).toBe(93)
    expect(periodFrom(new URLSearchParams('desde=ayer&hasta=hoy'), '2026-11-13').from).toBe('2026-11-07')
  })

  it('formats rates, delays and ticks', () => {
    expect(percent(0.873)).toBe('87 %')
    expect(percent(null)).toBe('—')
    expect(delay(12.4)).toBe('+12 min')
    expect(delay(-3)).toBe('−3 min')
    expect(delay(0.3)).toBe('a tiempo')
    expect(niceTicks(37)).toEqual([0, 10, 20, 30, 40])
    expect(niceTicks(1)).toEqual([0, 0.25, 0.5, 0.75, 1])
    expect(niceTicks(0)).toEqual([0, 1])
  })
})
