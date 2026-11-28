import { describe, expect, it } from 'vitest'
import { changeText, routeChanges } from './changes'
import type { DriverDay, Stop } from '../api/types'

function stop(id: string, sequence: number, notes: string[] = []): Stop {
  return {
    id,
    routeId: 'r1',
    sequence,
    customerName: `Tienda ${id}`,
    customerCode: null,
    address: null,
    phone: null,
    accessNotes: null,
    point: { latitude: 25.6, longitude: -100.3 },
    windows: [],
    serviceSeconds: 600,
    delivery: [],
    pickup: [],
    notes,
    amountDueCents: 0,
    plannedArrival: null,
    plannedDeparture: null,
    status: 'PENDING',
    arrivedAt: null,
    completedAt: null,
    failureReason: null,
    failureNotes: null,
    cancelledReason: null,
    orders: [],
    proof: null,
    version: 0,
  }
}

function day(stops: Stop[], routeId = 'r1'): DriverDay {
  return {
    serviceDate: '2026-11-12',
    settings: {
      timeZone: 'America/Mexico_City',
      currency: 'MXN',
      capacityDimensions: [],
      capacityUnits: [],
      requirePhoto: false,
      requireSignature: false,
      cashOnDelivery: false,
      geofenceRadiusMeters: 150,
      officePhone: null,
    },
    route: {
      id: routeId,
      status: 'STARTED',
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
      stops,
      breaks: [],
    },
  }
}

describe('routeChanges', () => {
  it('says nothing on the first download or when nothing the office does changed', () => {
    const today = day([stop('a', 1), stop('b', 2)])
    expect(routeChanges(undefined, today)).toEqual([])
    // What the driver did (a stop delivered) is no news to them
    const delivered = day([{ ...stop('a', 1), status: 'DELIVERED' }, stop('b', 2)])
    expect(routeChanges(today, delivered)).toEqual([])
  })

  it('names the stops added and taken away, and the new order', () => {
    const before = day([stop('a', 1), stop('b', 2), stop('c', 3)])
    const after = day([stop('c', 1), stop('a', 2), stop('d', 3)])

    const changes = routeChanges(before, after)

    expect(changes).toContainEqual({ kind: 'ADDED', stopId: 'd', customerName: 'Tienda d' })
    expect(changes).toContainEqual({ kind: 'REMOVED', stopId: 'b', customerName: 'Tienda b' })
    expect(changes).toContainEqual({ kind: 'REORDERED' })
    expect(changes.map(changeText)).toContain('Ya no vas a Tienda b')
  })

  it('passes on what a customer wrote and a new route', () => {
    const before = day([stop('a', 1, ['Acceso por atrás'])])
    const after = day([stop('a', 1, ['Acceso por atrás', 'Indicación del cliente: tocar el timbre'])])
    expect(routeChanges(before, after)).toEqual([
      { kind: 'NOTE', stopId: 'a', customerName: 'Tienda a', note: 'Indicación del cliente: tocar el timbre' },
    ])

    expect(routeChanges(day([], 'r1'), day([stop('a', 1)], 'r2'))).toEqual([
      { kind: 'NEW_ROUTE', vehicleName: 'Camión 1', stops: 1 },
    ])
  })
})
