import { describe, expect, it } from 'vitest'
import type { AlertView } from '../api/types'
import { groupAlerts, isPending } from './alert-groups'

function alert(overrides: Partial<AlertView>): AlertView {
  return {
    id: 'a',
    serviceDate: '2026-11-13',
    routeId: 'r1',
    stopId: 's1',
    kind: 'RUNNING_LATE',
    vehicleName: 'Camión 1',
    customerName: 'Abarrotes',
    minutesLate: 10,
    distanceMeters: null,
    reason: null,
    detail: null,
    createdAt: '2026-11-13T15:00:00Z',
    acknowledgedAt: null,
    resolvedAt: null,
    requestId: null,
    reply: null,
    repliedAt: null,
    ...overrides,
  }
}

describe('groupAlerts', () => {
  it('shows a late truck once per route, with the newest alert still waiting', () => {
    const groups = groupAlerts([
      alert({ id: '1', stopId: 's1', createdAt: '2026-11-13T15:00:00Z' }),
      alert({ id: '2', stopId: 's2', createdAt: '2026-11-13T15:10:00Z' }),
      alert({ id: '3', stopId: 's3', createdAt: '2026-11-13T15:20:00Z', resolvedAt: '2026-11-13T15:30:00Z' }),
    ])

    expect(groups).toHaveLength(1)
    expect(groups[0].alerts).toHaveLength(3)
    expect(groups[0].pending.map((a) => a.id)).toEqual(['2', '1'])
    expect(groups[0].shown.id).toBe('2')
  })

  it('keeps failed stops apart and puts what waits first', () => {
    const groups = groupAlerts([
      alert({ id: 'late', createdAt: '2026-11-13T16:00:00Z', acknowledgedAt: '2026-11-13T16:01:00Z' }),
      alert({ id: 'f1', kind: 'STOP_FAILED', createdAt: '2026-11-13T15:00:00Z' }),
      alert({ id: 'f2', kind: 'STOP_FAILED', createdAt: '2026-11-13T14:00:00Z' }),
    ])

    expect(groups.map((group) => group.shown.id)).toEqual(['f1', 'f2', 'late'])
  })

  it('treats an alert closed by a delivery as no longer waiting', () => {
    expect(isPending(alert({ resolvedAt: '2026-11-13T15:30:00Z' }))).toBe(false)
    expect(isPending(alert({}))).toBe(true)
  })
})
