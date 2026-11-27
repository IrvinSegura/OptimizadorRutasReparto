import { describe, expect, it } from 'vitest'
import type { RouteSummary, StopView } from '../api/types'
import { filterStops, minutesOffPlan, timeBreakdown } from './route-stats'

const route = {
  id: 'r1',
  status: 'STARTED',
  plannedStart: '2026-11-12T14:00:00Z',
  plannedEnd: '2026-11-12T18:00:00Z',
  completedAt: null,
  nextStopId: 's2',
} as RouteSummary

function stop(id: string, status: StopView['status'], arrival: string, departure: string, service: number): StopView {
  return {
    id,
    status,
    plannedArrival: arrival,
    plannedDeparture: departure,
    serviceSeconds: service,
  } as StopView
}

const stops = [
  // Arrives 14:30, waits 10 min for the window, serves 15 min
  stop('s1', 'DELIVERED', '2026-11-12T14:30:00Z', '2026-11-12T14:55:00Z', 900),
  stop('s2', 'PENDING', '2026-11-12T15:30:00Z', '2026-11-12T15:50:00Z', 1200),
  stop('s3', 'CANCELLED', '2026-11-12T16:30:00Z', '2026-11-12T17:00:00Z', 1800),
]

describe('route stats', () => {
  it('splits the planned day into driving, service and waiting', () => {
    const time = timeBreakdown(route, stops)
    expect(time.total).toBe(4 * 3600)
    expect(time.service).toBe(900 + 1200)
    expect(time.waiting).toBe(600)
    expect(time.driving).toBe(4 * 3600 - 2100 - 600)
  })

  it('compares the next stop estimate with its plan while the route runs', () => {
    const late = [{ stopId: 's2', eta: '2026-11-12T15:42:00Z' }] as Parameters<typeof minutesOffPlan>[2]
    expect(minutesOffPlan(route, stops, late)).toBe(12)
    expect(minutesOffPlan({ ...route, status: 'ASSIGNED' }, stops, late)).toBeNull()
    expect(
      minutesOffPlan({ ...route, status: 'COMPLETED', completedAt: '2026-11-12T17:50:00Z' }, stops, []),
    ).toBe(-10)
  })

  it('filters open and closed stops, hiding cancelled ones', () => {
    expect(filterStops(stops, 'open').map((s) => s.id)).toEqual(['s2'])
    expect(filterStops(stops, 'closed').map((s) => s.id)).toEqual(['s1'])
    expect(filterStops(stops, 'all')).toHaveLength(3)
  })
})
