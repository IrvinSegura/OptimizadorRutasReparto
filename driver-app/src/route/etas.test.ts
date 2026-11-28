import { describe, expect, it } from 'vitest'
import { expectedArrival } from './etas'
import type { Stop } from '../api/types'

function stop(status: Stop['status']): Stop {
  return { id: 's1', status, plannedArrival: '2026-11-13T15:00:00.000Z' } as Stop
}

const now = Date.parse('2026-11-13T17:00:00.000Z')

describe('expected arrival', () => {
  it('follows the latest estimate of a stop still to visit', () => {
    const estimates = new Map([['s1', '2026-11-13T17:40:00.000Z']])
    expect(expectedArrival(stop('PENDING'), estimates, now)).toBe('2026-11-13T17:40:00.000Z')
  })

  it('never shows an estimate that already passed: the truck arrives any moment', () => {
    const estimates = new Map([['s1', '2026-11-13T16:30:00.000Z']])
    expect(expectedArrival(stop('PENDING'), estimates, now)).toBe('2026-11-13T17:00:00.000Z')
  })

  it('keeps the planned time without an estimate or once the stop is closed', () => {
    expect(expectedArrival(stop('PENDING'), new Map(), now)).toBe('2026-11-13T15:00:00.000Z')
    const estimates = new Map([['s1', '2026-11-13T17:40:00.000Z']])
    expect(expectedArrival(stop('DELIVERED'), estimates, now)).toBe('2026-11-13T15:00:00.000Z')
  })
})
