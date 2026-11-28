import { describe, expect, it } from 'vitest'
import { composeDay, nextStop, openBreak, stopWithin } from './local'
import type { DriverAction, DriverDay, Stop } from '../api/types'

function stop(id: string, sequence: number, latitude: number): Stop {
  return {
    id,
    routeId: 'r1',
    sequence,
    customerName: `Tienda ${sequence}`,
    customerCode: null,
    address: null,
    phone: null,
    accessNotes: null,
    point: { latitude, longitude: -100.3 },
    windows: [],
    serviceSeconds: 600,
    delivery: [],
    pickup: [],
    notes: [],
    amountDueCents: 0,
    plannedArrival: null,
    plannedDeparture: null,
    status: 'PENDING',
    arrivedAt: null,
    completedAt: null,
    failureReason: null,
    failureNotes: null,
    cancelledReason: null,
    orders: [{ orderId: `${id}-o1`, orderRef: 'P-1', outcome: null, reason: null }],
    proof: null,
    version: 0,
  }
}

const day: DriverDay = {
  serviceDate: '2026-11-11',
  settings: {
    timeZone: 'America/Mexico_City',
    currency: 'MXN',
    capacityDimensions: [],
    capacityUnits: [],
    requirePhoto: true,
    requireSignature: true,
    cashOnDelivery: false,
    geofenceRadiusMeters: 150,
    officePhone: null,
  },
  route: {
    id: 'r1',
    status: 'ASSIGNED',
    vehicleName: 'Camión 1',
    plate: null,
    depotName: null,
    depot: { latitude: 25.7, longitude: -100.2 },
    plannedStart: null,
    plannedEnd: null,
    startedAt: null,
    completedAt: null,
    odometerStartKm: null,
    cashCountedCents: null,
    version: 0,
    stops: [stop('s1', 1, 25.6), stop('s2', 2, 25.65)],
    breaks: [],
  },
}

function action(kind: DriverAction['kind'], fields: Partial<DriverAction> = {}): DriverAction {
  return { clientActionId: crypto.randomUUID(), kind, deviceTime: '2026-11-11T15:00:00Z', routeId: 'r1', ...fields }
}

describe('composeDay', () => {
  it('moves the day on with the actions still queued', () => {
    const result = composeDay(day, [
      action('START_ROUTE', { odometerKm: 100 }),
      action('ARRIVE', { stopId: 's1' }),
      action('DELIVER', { stopId: 's1', orders: [{ orderId: 's1-o1', outcome: 'DELIVERED' }], photoIds: ['p'] }),
    ])

    expect(result.route!.status).toBe('STARTED')
    expect(result.route!.stops[0].status).toBe('DELIVERED')
    expect(result.route!.stops[0].proof!.photos).toBe(1)
    expect(nextStop(result)!.id).toBe('s2')
  })

  it('fails a stop whose orders were all rejected, as the server does', () => {
    const result = composeDay(day, [
      action('START_ROUTE'),
      action('DELIVER', { stopId: 's2', orders: [{ orderId: 's2-o1', outcome: 'REJECTED' }] }),
    ])

    expect(result.route!.stops[1].status).toBe('FAILED')
    expect(result.route!.stops[1].failureReason).toBe('ORDER_REJECTED')
  })

  it('does not finish a route with stops still open', () => {
    const result = composeDay(day, [action('START_ROUTE'), action('COMPLETE_ROUTE')])

    expect(result.route!.status).toBe('STARTED')
  })

  it('opens one break at a time and closes it, also with the day', () => {
    const paused = composeDay(day, [
      action('START_ROUTE'),
      action('START_BREAK', { deviceTime: '2026-11-11T16:00:00Z' }),
      action('START_BREAK', { deviceTime: '2026-11-11T16:05:00Z' }),
    ])
    expect(paused.route!.breaks).toHaveLength(1)
    expect(openBreak(paused.route!)!.startedAt).toBe('2026-11-11T16:00:00Z')

    const resumed = composeDay(paused, [action('END_BREAK', { deviceTime: '2026-11-11T16:30:00Z' })])
    expect(openBreak(resumed.route!)).toBeNull()
    expect(resumed.route!.breaks[0].endedAt).toBe('2026-11-11T16:30:00Z')

    // Before the route starts there is nothing to pause
    expect(composeDay(day, [action('START_BREAK')]).route!.breaks).toHaveLength(0)
  })

  it('ignores actions for another route, such as yesterday’s', () => {
    expect(composeDay(day, [action('START_ROUTE', { routeId: 'other' })])).toBe(day)
  })
})

describe('stopWithin', () => {
  const started = composeDay(day, [action('START_ROUTE')])

  it('finds the pending stop whose geofence the phone is in', () => {
    expect(stopWithin(started, { latitude: 25.6005, longitude: -100.3 })!.id).toBe('s1')
    expect(stopWithin(started, { latitude: 25.62, longitude: -100.3 })).toBeNull()
  })

  it('suggests nothing before the route starts or while the driver is at a stop', () => {
    expect(stopWithin(day, { latitude: 25.6, longitude: -100.3 })).toBeNull()
    const atStop = composeDay(started, [action('ARRIVE', { stopId: 's2' })])
    expect(stopWithin(atStop, { latitude: 25.6, longitude: -100.3 })).toBeNull()
  })
})
