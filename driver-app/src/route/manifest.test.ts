import { describe, expect, it } from 'vitest'
import { loadOrder, toggle, totals } from './manifest'
import type { DriverRoute, Stop, StopStatus } from '../api/types'

function stop(id: string, sequence: number, delivery: number[], status: StopStatus = 'PENDING'): Stop {
  return {
    id,
    routeId: 'r1',
    sequence,
    customerName: `Tienda ${sequence}`,
    customerCode: null,
    address: null,
    phone: null,
    accessNotes: null,
    point: { latitude: 25.7, longitude: -100.3 },
    windows: [],
    serviceSeconds: 600,
    delivery,
    pickup: [0, 2],
    notes: [],
    amountDueCents: 0,
    plannedArrival: null,
    plannedDeparture: null,
    status,
    arrivedAt: null,
    completedAt: null,
    failureReason: null,
    failureNotes: null,
    cancelledReason: null,
    orders: [{ orderId: `${id}-o1`, orderRef: `P-${sequence}`, outcome: null, reason: null }],
    proof: null,
    version: 0,
  }
}

function route(stops: Stop[]): DriverRoute {
  return {
    id: 'r1',
    status: 'ASSIGNED',
    vehicleName: 'Camión 1',
    plate: null,
    depotName: null,
    depot: { latitude: 25.7, longitude: -100.3 },
    plannedStart: null,
    plannedEnd: null,
    startedAt: null,
    completedAt: null,
    odometerStartKm: null,
    cashCountedCents: null,
    version: 0,
    stops,
    breaks: [],
  }
}

describe('loadOrder', () => {
  it('puts the last stop first, so the first stop ends up by the door', () => {
    const items = loadOrder(route([stop('a', 1, [1000, 2]), stop('b', 2, [500, 1]), stop('c', 3, [200, 4])]))
    expect(items.map((item) => [item.position, item.stop.id])).toEqual([
      [1, 'c'],
      [2, 'b'],
      [3, 'a'],
    ])
  })

  it('leaves out cancelled stops and the ones already delivered', () => {
    const items = loadOrder(
      route([stop('a', 1, [1, 1], 'DELIVERED'), stop('b', 2, [1, 1], 'CANCELLED'), stop('c', 3, [1, 1], 'ARRIVED')]),
    )
    expect(items.map((item) => item.stop.id)).toEqual(['c'])
  })
})

describe('totals', () => {
  it('adds each dimension over the stops', () => {
    const items = loadOrder(route([stop('a', 1, [1000, 2]), stop('b', 2, [500, 1])]))
    expect(totals(items, 'delivery')).toEqual([1500, 3])
    expect(totals(items, 'pickup')).toEqual([0, 4])
  })
})

describe('toggle', () => {
  it('ticks and unticks, and forgets stops no longer on the list', () => {
    const items = loadOrder(route([stop('a', 1, [1, 1]), stop('b', 2, [1, 1])]))
    expect(toggle([], 'a', items)).toEqual(['a'])
    expect(toggle(['a', 'b'], 'a', items)).toEqual(['b'])
    expect(toggle(['gone', 'a'], 'b', items)).toEqual(['a', 'b'])
  })
})
