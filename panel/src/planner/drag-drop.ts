import type { PlacementOutcome, ScenarioDetail, StopPlacements } from '../api/types'
import { distance, money } from '../lib/format'
import type { RouteView } from './plan'
import { tr } from '../lib/i18n'

export type LngLat = [number, number]

export interface ScreenPoint {
  x: number
  y: number
}

/** Where a dragged stop would land: between two points of a route, which becomes its place there. */
export interface DropTarget {
  vehicleId: string
  vehicleName: string
  color: string
  /** Its place among the vehicle's other stops, from 0, as the API takes it */
  position: number
  /** The stop is already there */
  current: boolean
  /** The points it would go between, for drawing the detour */
  from: LngLat
  to: LngLat
}

/** Farther than this from every route, a drop goes nowhere */
export const DROP_RADIUS_PX = 40

/**
 * The route segment nearest to the pointer, on screen. Each route is its depot, its stops without the dragged one and
 * the depot again: the gap between the k-th and the next point is place k, the way the API counts places with the
 * stop taken out.
 */
export function dropTarget(
  pointer: ScreenPoint,
  routes: RouteView[],
  detail: ScenarioDetail,
  visitId: string,
  project: (point: LngLat) => ScreenPoint,
  radius = DROP_RADIUS_PX,
): DropTarget | null {
  let nearest: { target: DropTarget; distance: number } | null = null
  for (const view of routes) {
    const depot = detail.problem.depots.find((candidate) => candidate.id === view.shift?.depotId)
    const currentIndex = view.stops.findIndex(({ visit }) => visit.id === visitId)
    const others = view.stops
      .filter(({ visit }) => visit.id !== visitId)
      .map(({ visit }) => [visit.longitude, visit.latitude] as LngLat)
    const home: LngLat[] = depot ? [[depot.longitude, depot.latitude]] : []
    const chain = [...home, ...others, ...home]
    // Without a depot the first gap is between the first two stops: place 1
    const offset = depot ? 0 : 1
    for (let index = 0; index + 1 < chain.length; index++) {
      const away = segmentDistance(pointer, project(chain[index]), project(chain[index + 1]))
      if (away <= radius && (nearest === null || away < nearest.distance)) {
        const position = index + offset
        nearest = {
          distance: away,
          target: {
            vehicleId: view.route.vehicleId,
            vehicleName: view.shift?.vehicleName ?? tr('Camión', 'Truck'),
            color: view.color,
            position,
            current: position === currentIndex,
            from: chain[index],
            to: chain[index + 1],
          },
        }
      }
    }
  }
  return nearest?.target ?? null
}

/** Pixels from a point to the segment between a and b. */
export function segmentDistance(point: ScreenPoint, a: ScreenPoint, b: ScreenPoint): number {
  const dx = b.x - a.x
  const dy = b.y - a.y
  const length = dx * dx + dy * dy
  const along = length === 0 ? 0 : Math.max(0, Math.min(1, ((point.x - a.x) * dx + (point.y - a.y) * dy) / length))
  return Math.hypot(point.x - (a.x + along * dx), point.y - (a.y + along * dy))
}

export interface DropHint {
  title: string
  detail: string | null
  tone: 'neutral' | 'better' | 'worse' | 'breaks'
}

/** What the label next to the pointer says while dragging: where the stop would go and what the plan gains. */
export function dropHint(target: DropTarget | null, placements: StopPlacements | undefined, currency: string): DropHint {
  if (target === null) {
    return { title: tr('Suelta sobre una ruta', 'Drop on a route'), detail: null, tone: 'neutral' }
  }
  if (target.current) {
    return { title: tr('Ya está ahí', 'It is already there'), detail: null, tone: 'neutral' }
  }
  const title = tr(`${target.vehicleName} · parada ${target.position + 1}`, `${target.vehicleName} · stop ${target.position + 1}`)
  const outcome = placements ? outcomeAt(placements, target.vehicleId, target.position) : undefined
  if (!placements || !outcome) {
    return { title, detail: tr('Calculando…', 'Working out…'), tone: 'neutral' }
  }
  const cost = outcome.costCents - placements.kpis.costCents
  const parts = [signed(cost, (value) => money(value, currency)), signed(outcome.distanceMeters - placements.kpis.distanceMeters, distance)]
  const late = outcome.lateStops - placements.kpis.lateStops
  if (late !== 0) {
    parts.push(`${late > 0 ? '+' : '−'}${Math.abs(late)} ${tr('tarde', 'late')}`)
  }
  if (breaksRules(outcome, placements)) {
    return { title, detail: `${tr('Rompe reglas', 'Breaks rules')} · ${parts.join(' · ')}`, tone: 'breaks' }
  }
  return { title, detail: parts.join(' · '), tone: cost < 0 ? 'better' : cost > 0 ? 'worse' : 'neutral' }
}

export function outcomeAt(placements: StopPlacements, vehicleId: string | null, position: number): PlacementOutcome | undefined {
  if (vehicleId === null) {
    return placements.leftOut
  }
  return placements.vehicles
    .find((vehicle) => vehicle.vehicleId === vehicleId)
    ?.positions.find((outcome) => outcome.position === position)
}

/** The plan would break more hard rules than it does now. */
export function breaksRules(outcome: PlacementOutcome | undefined, placements: StopPlacements): boolean {
  return outcome !== undefined && outcome.hardScore < placements.hardScore
}

/** "+$120.00", "−3.2 km", "sin cambio" */
export function signed(delta: number, format: (value: number) => string): string {
  if (delta === 0) {
    return tr('sin cambio', 'no change')
  }
  return `${delta > 0 ? '+' : '−'}${format(Math.abs(delta))}`
}

/**
 * The place among a route's other stops that a time of day falls in: before the first one whose service is mostly
 * later.
 */
export function scheduleGap(view: RouteView, visitId: string, seconds: number): number {
  return view.stops.filter(
    ({ visit, stop }) => visit.id !== visitId && (stop.serviceStartsAt + stop.departsAt) / 2 < seconds,
  ).length
}

/**
 * Where a stop dragged on the schedule lands: the row's vehicle, before the first of its other stops that starts
 * after the time the pointer is at. Its points are the neighbors it would go between, as on the map.
 */
export function ganttTarget(view: RouteView, detail: ScenarioDetail, visitId: string, seconds: number): DropTarget {
  const others = view.stops.filter(({ visit }) => visit.id !== visitId)
  const position = scheduleGap(view, visitId, seconds)
  const currentIndex = view.stops.findIndex(({ visit }) => visit.id === visitId)
  const depot = detail.problem.depots.find((candidate) => candidate.id === view.shift?.depotId)
  const home: LngLat | null = depot ? [depot.longitude, depot.latitude] : null
  const point = (index: number): LngLat | null => {
    const neighbor = others[index]?.visit
    return neighbor ? [neighbor.longitude, neighbor.latitude] : home
  }
  const dragged = detail.problem.visits.find((visit) => visit.id === visitId)
  const fallback: LngLat = dragged ? [dragged.longitude, dragged.latitude] : [0, 0]
  return {
    vehicleId: view.route.vehicleId,
    vehicleName: view.shift?.vehicleName ?? tr('Camión', 'Truck'),
    color: view.color,
    position,
    current: currentIndex >= 0 && position === currentIndex,
    from: point(position - 1) ?? fallback,
    to: point(position) ?? fallback,
  }
}
