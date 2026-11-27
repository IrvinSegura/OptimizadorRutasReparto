import { describe, expect, it } from 'vitest'
import type { OrderSummary } from '../api/types'
import { gains } from './ReoptimizeDialog'

const base: OrderSummary = {
  problems: 0,
  lateStops: 0,
  zoneStops: 0,
  lateMinutes: 0,
  returnsAt: '2026-11-13T18:00:00Z',
  meters: 40_000,
  overShift: false,
  overWorkday: false,
}

describe('gains', () => {
  it('says nothing when the proposal is the same', () => {
    expect(gains({ current: base, proposed: base })).toEqual([])
  })

  it('lists stops no longer late, zones avoided, time and distance saved', () => {
    const current = { ...base, lateStops: 2, zoneStops: 1, problems: 3 }
    const proposed = { ...base, returnsAt: '2026-11-13T17:35:00Z', meters: 37_500 }
    const lines = gains({ current, proposed })
    expect(lines).toHaveLength(4)
    expect(lines[0]).toBe('2 paradas dejan de llegar tarde')
    expect(lines[1]).toBe('1 parada sale del horario restringido')
    expect(lines[2]).toMatch(/^regresa .* antes$/)
    expect(lines[3]).toMatch(/menos$/)
  })

  it('counts minutes less late when the same stops are still late, and a shift no longer overrun', () => {
    const current = { ...base, lateStops: 2, lateMinutes: 362, problems: 3, overShift: true }
    const proposed = { ...base, lateStops: 2, lateMinutes: 352, problems: 2 }
    expect(gains({ current, proposed })).toEqual(['10 min menos de retraso', 'regresa dentro del turno'])
  })

  it('ignores gains too small to matter', () => {
    const proposed = { ...base, returnsAt: '2026-11-13T17:59:30Z', meters: 39_950 }
    expect(gains({ current: base, proposed })).toEqual([])
  })
})
