import { describe, expect, it } from 'vitest'
import type { ScenarioDetail } from '../api/types'
import { boundsOf, lineOf, routesOf, timeScaleOf } from './plan'

const detail: ScenarioDetail = {
  summary: {} as ScenarioDetail['summary'],
  problem: {
    dimensions: ['WEIGHT'],
    windowToleranceMinutes: 0,
    depots: [{ id: 'd', name: 'CEDIS', latitude: 25.7, longitude: -100.2 }],
    shifts: [
      shift('v1', 'Camión 1', '07:00:00', '16:00:00'),
      shift('v2', 'Camión 2', '06:30:00', '15:00:00'),
      shift('v3', 'Camión 3', '07:00:00', '16:00:00'),
    ],
    visits: [visit('a', 25.6, -100.3), visit('b', 25.8, -100.1)],
    skipped: [],
  },
  solution: {
    hardScore: 0,
    mediumScore: 0,
    softScore: -10,
    finished: true,
    unassignedVisitIds: [],
    kpis: {} as NonNullable<ScenarioDetail['solution']>['kpis'],
    routes: [
      route('v3', [stop('b', 9 * 3_600)]),
      route('v1', [stop('a', 8 * 3_600)]),
      route('v2', []),
    ],
  },
}

describe('plan helpers', () => {
  it('keeps routes with stops in the order of the vehicles, numbering their stops', () => {
    const routes = routesOf(detail)
    expect(routes.map((view) => view.route.vehicleId)).toEqual(['v1', 'v3'])
    expect(routes[0].stops[0]).toMatchObject({ sequence: 1, visit: { id: 'a' } })
    expect(routes[0].color).not.toBe(routes[1].color)
  })

  it('draws straight lines through the depot when the routing engine has no line', () => {
    const [first] = routesOf(detail)
    expect(lineOf(first, detail, undefined)).toEqual([
      [-100.2, 25.7],
      [-100.3, 25.6],
      [-100.2, 25.7],
    ])
    expect(
      lineOf(first, detail, [{ vehicleId: 'v1', points: [{ latitude: 1, longitude: 2 }, { latitude: 3, longitude: 4 }] }]),
    ).toEqual([
      [2, 1],
      [4, 3],
    ])
  })

  it('spans whole hours from the earliest shift to the latest return', () => {
    const scale = timeScaleOf(routesOf(detail))
    expect(scale.start).toBe(7 * 3_600)
    expect(scale.end).toBe(16 * 3_600)
    expect(scale.ticks).toHaveLength(10)
  })

  it('fits the depots and every stop', () => {
    expect(boundsOf(detail)).toEqual([
      [-100.3, 25.6],
      [-100.1, 25.8],
    ])
  })
})

function shift(vehicleId: string, vehicleName: string, starts: string, ends: string) {
  return {
    vehicleId,
    vehicleName,
    plate: null,
    driverId: null,
    driverName: null,
    depotId: 'd',
    starts,
    ends,
    maxWorkMinutes: 540,
    capacity: [1_000_000],
    skills: [],
  }
}

function visit(id: string, latitude: number, longitude: number) {
  return {
    id,
    orderIds: [`o-${id}`],
    orderRefs: [`P-${id}`],
    locationId: `l-${id}`,
    customerCode: id,
    customerName: `Tienda ${id}`,
    address: null,
    latitude,
    longitude,
    windows: [],
    serviceSeconds: 600,
    delivery: [1_000],
    pickup: [0],
    priority: 'NORMAL' as const,
    requiredSkills: [],
    amountDueCents: 0,
  }
}

function route(vehicleId: string, stops: ReturnType<typeof stop>[]) {
  return {
    vehicleId,
    leavesAt: 7 * 3_600 + 1_800,
    returnsAt: stops.length ? 10 * 3_600 + 600 : 7 * 3_600 + 1_800,
    distanceMeters: 10_000,
    driveSeconds: 1_200,
    workSeconds: 3_600,
    costCents: 10_000,
    peakLoad: [1_000],
    stops,
    locked: false,
    co2Grams: 2_700,
  }
}

function stop(visitId: string, arrivesAt: number) {
  return {
    visitId,
    arrivesAt,
    serviceStartsAt: arrivesAt,
    departsAt: arrivesAt + 600,
    waitSeconds: 0,
    lateSeconds: 0,
    pinned: false,
  }
}
