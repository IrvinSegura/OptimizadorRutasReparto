import { describe, expect, it } from 'vitest'
import type { PlacementOutcome, ScenarioDetail, StopPlacements } from '../api/types'
import { dropHint, dropTarget, ganttTarget, segmentDistance, type DropTarget, type LngLat } from './drag-drop'
import type { RouteView } from './plan'

// Longitude and latitude stand for screen pixels, so distances read straight off the coordinates
const project = ([x, y]: LngLat) => ({ x, y })

const detail = {
  problem: { depots: [{ id: 'depot', name: 'Patio', longitude: 0, latitude: 0 }], visits: [] },
} as unknown as ScenarioDetail

function route(vehicleId: string, points: [string, LngLat][]): RouteView {
  return {
    route: { vehicleId } as RouteView['route'],
    shift: { vehicleId, vehicleName: `Camión ${vehicleId}`, depotId: 'depot' } as RouteView['shift'],
    color: '#123456',
    stops: points.map(([id, [longitude, latitude]], index) => ({
      stop: {} as RouteView['stops'][number]['stop'],
      visit: { id, longitude, latitude } as RouteView['stops'][number]['visit'],
      sequence: index + 1,
    })),
  }
}

// East: depot → (100,0) → (200,0) → depot. North: depot → (0,100) → (0,200) → depot.
const east = route('E', [
  ['e1', [100, 0]],
  ['e2', [200, 0]],
])
const north = route('N', [
  ['n1', [0, 100]],
  ['n2', [0, 200]],
])

describe('dropTarget', () => {
  it('takes the gap of the nearest route as the place, counted like the API', () => {
    const target = dropTarget({ x: 150, y: 10 }, [east, north], detail, 'n1', project)
    expect(target).toMatchObject({ vehicleId: 'E', vehicleName: 'Camión E', position: 1, current: false })
    expect(target?.from).toEqual([100, 0])
    expect(target?.to).toEqual([200, 0])

    // Between the depot and the first stop is the first place
    expect(dropTarget({ x: 3, y: 50 }, [east, north], detail, 'e1', project)?.position).toBe(0)
  })

  it('counts its own route without the stop being dragged', () => {
    // Without n1, north is depot → (0,200) → depot: near (0,100) is the gap before n2, where n1 already is
    const same = dropTarget({ x: 5, y: 100 }, [north], detail, 'n1', project)
    expect(same).toMatchObject({ vehicleId: 'N', position: 0, current: true })

    // Between n2 and n3 is a new place for n1
    const later = dropTarget({ x: 5, y: 250 }, [route('N', [['n1', [0, 100]], ['n2', [0, 200]], ['n3', [0, 300]]])], detail, 'n1', project)
    expect(later).toMatchObject({ position: 1, current: false })
  })

  it('finds nothing far from every route', () => {
    expect(dropTarget({ x: 150, y: 150 }, [east, north], detail, 'x', project)).toBeNull()
  })
})

describe('segmentDistance', () => {
  it('measures to the segment, not the line through it', () => {
    expect(segmentDistance({ x: 5, y: 3 }, { x: 0, y: 0 }, { x: 10, y: 0 })).toBe(3)
    expect(segmentDistance({ x: 13, y: 4 }, { x: 0, y: 0 }, { x: 10, y: 0 })).toBe(5)
    expect(segmentDistance({ x: 3, y: 4 }, { x: 0, y: 0 }, { x: 0, y: 0 })).toBe(5)
  })
})

describe('dropHint', () => {
  const target: DropTarget = {
    vehicleId: 'E',
    vehicleName: 'Camión E',
    color: '#123456',
    position: 1,
    current: false,
    from: [0, 0],
    to: [1, 1],
  }
  const outcome = (changes: Partial<PlacementOutcome>): PlacementOutcome => ({
    position: 1,
    afterCustomer: 'Tienda',
    current: false,
    hardScore: 0,
    mediumScore: 0,
    softScore: 0,
    costCents: 10_000,
    distanceMeters: 5_000,
    workSeconds: 3_600,
    lateStops: 0,
    ...changes,
  })
  const placements = (moved: PlacementOutcome): StopPlacements =>
    ({
      hardScore: 0,
      kpis: { costCents: 10_000, distanceMeters: 5_000, lateStops: 0 },
      vehicles: [{ vehicleId: 'E', positions: [moved] }],
    }) as unknown as StopPlacements

  it('says where it would go and what the plan gains', () => {
    const hint = dropHint(target, placements(outcome({ costCents: 9_000, distanceMeters: 3_800 })), 'MXN')
    expect(hint.title).toBe('Camión E · parada 2')
    expect(hint.detail).toContain('−')
    expect(hint.detail).toContain('1.2 km')
    expect(hint.tone).toBe('better')
  })

  it('warns when the plan would break a rule it keeps now', () => {
    const hint = dropHint(target, placements(outcome({ hardScore: -1, lateStops: 1 })), 'MXN')
    expect(hint.tone).toBe('breaks')
    expect(hint.detail).toMatch(/^Rompe reglas · sin cambio · sin cambio · \+1 tarde$/)
  })

  it('asks for a route, says when it is already there, and waits for the figures', () => {
    expect(dropHint(null, undefined, 'MXN').title).toBe('Suelta sobre una ruta')
    expect(dropHint({ ...target, current: true }, undefined, 'MXN').title).toBe('Ya está ahí')
    expect(dropHint(target, undefined, 'MXN').detail).toBe('Calculando…')
  })
})

describe('ganttTarget', () => {
  // Services at 9:00–9:10, 10:00–10:10 and 11:00–11:10
  const timed = (view: RouteView): RouteView => ({
    ...view,
    route: { ...view.route, leavesAt: 8 * 3600 } as RouteView['route'],
    stops: view.stops.map((entry, index) => ({
      ...entry,
      stop: { serviceStartsAt: (9 + index) * 3600, departsAt: (9 + index) * 3600 + 600 } as RouteView['stops'][number]['stop'],
    })),
  })
  const day = timed(route('D', [['d1', [10, 0]], ['d2', [20, 0]], ['d3', [30, 0]]]))

  it('lands before the first other stop served after the time it is let go at', () => {
    const target = ganttTarget(day, detail, 'x', 10.5 * 3600)
    expect(target.vehicleId).toBe('D')
    expect(target.position).toBe(2)
    expect(target.current).toBe(false)
    expect(target.from).toEqual([20, 0])
    expect(target.to).toEqual([30, 0])
  })

  it('goes between the depot and a stop at either end', () => {
    expect(ganttTarget(day, detail, 'x', 7 * 3600)).toMatchObject({ position: 0, from: [0, 0], to: [10, 0] })
    expect(ganttTarget(day, detail, 'x', 15 * 3600)).toMatchObject({ position: 3, from: [30, 0], to: [0, 0] })
  })

  it('counts places without the dragged stop and knows when it stays put', () => {
    // d1 dragged a little later than its own slot, still before d2
    expect(ganttTarget(day, detail, 'd1', 9.5 * 3600)).toMatchObject({ position: 0, current: true })
    expect(ganttTarget(day, detail, 'd1', 10.5 * 3600)).toMatchObject({ position: 1, current: false })
  })
})
