import { secondsOf } from '../lib/format'
import type { PlannedRoute, ProblemShift, ProblemVisit, RouteGeometry, ScenarioDetail } from '../api/types'

// Distinct on light and dark maps; repeats past twelve routes
const PALETTE = [
  '#1f6feb',
  '#d1242f',
  '#1a7f37',
  '#bf8700',
  '#8250df',
  '#0a8f8f',
  '#e16f24',
  '#bf3989',
  '#57606a',
  '#4d7c0f',
  '#0550ae',
  '#953800',
]

export function colorOf(index: number): string {
  return PALETTE[index % PALETTE.length]
}

/** A route as the screens show it: its vehicle, its color and its stops with what each one delivers. */
export interface RouteView {
  route: PlannedRoute
  shift: ProblemShift | undefined
  color: string
  stops: { stop: PlannedRoute['stops'][number]; visit: ProblemVisit; sequence: number }[]
}

/**
 * Routes that have stops, in the order of the snapshot's vehicles, each with a stable color.
 */
export function routesOf(detail: ScenarioDetail): RouteView[] {
  if (!detail.solution) {
    return []
  }
  const visits = new Map(detail.problem.visits.map((visit) => [visit.id, visit]))
  const shifts = new Map(detail.problem.shifts.map((shift) => [shift.vehicleId, shift]))
  const order = new Map(detail.problem.shifts.map((shift, index) => [shift.vehicleId, index]))
  return detail.solution.routes
    .filter((route) => route.stops.length > 0)
    .sort((a, b) => (order.get(a.vehicleId) ?? 0) - (order.get(b.vehicleId) ?? 0))
    .map((route, index) => ({
      route,
      shift: shifts.get(route.vehicleId),
      color: colorOf(index),
      stops: route.stops.flatMap((stop, position) => {
        const visit = visits.get(stop.visitId)
        return visit ? [{ stop, visit, sequence: position + 1 }] : []
      }),
    }))
}

/**
 * The line of each route: the routing engine's when it has one, else straight from the depot through the stops and
 * back, so the map shows something even without OSRM.
 */
export function lineOf(view: RouteView, detail: ScenarioDetail, geometry: RouteGeometry[] | undefined): [number, number][] {
  const traced = geometry?.find((line) => line.vehicleId === view.route.vehicleId)
  if (traced && traced.points.length > 1) {
    return traced.points.map((point) => [point.longitude, point.latitude])
  }
  const depot = detail.problem.depots.find((candidate) => candidate.id === view.shift?.depotId)
  const stops = view.stops.map(({ visit }) => [visit.longitude, visit.latitude] as [number, number])
  return depot ? [[depot.longitude, depot.latitude], ...stops, [depot.longitude, depot.latitude]] : stops
}

export interface TimeScale {
  start: number
  end: number
  ticks: number[]
}

/**
 * The hours the Gantt spans: from the earliest departure or shift start to the latest return or shift end, rounded
 * out to whole hours, with a tick every hour (every two past fourteen hours).
 */
export function timeScaleOf(routes: RouteView[]): TimeScale {
  const starts: number[] = []
  const ends: number[] = []
  for (const view of routes) {
    starts.push(view.route.leavesAt)
    ends.push(view.route.returnsAt)
    if (view.shift) {
      starts.push(secondsOf(view.shift.starts))
      ends.push(secondsOf(view.shift.ends))
    }
  }
  if (starts.length === 0) {
    return { start: 6 * 3_600, end: 18 * 3_600, ticks: hourTicks(6 * 3_600, 18 * 3_600) }
  }
  const start = Math.floor(Math.min(...starts) / 3_600) * 3_600
  const end = Math.max(start + 3_600, Math.ceil(Math.max(...ends) / 3_600) * 3_600)
  return { start, end, ticks: hourTicks(start, end) }
}

function hourTicks(start: number, end: number): number[] {
  const step = end - start > 14 * 3_600 ? 7_200 : 3_600
  const ticks: number[] = []
  for (let tick = start; tick <= end; tick += step) {
    ticks.push(tick)
  }
  return ticks
}

/** Bounds of every point on the plan, for fitting the map: [[west, south], [east, north]]. */
export function boundsOf(detail: ScenarioDetail): [[number, number], [number, number]] | null {
  const points = [
    ...detail.problem.depots.map((depot) => [depot.longitude, depot.latitude]),
    ...detail.problem.visits.map((visit) => [visit.longitude, visit.latitude]),
  ]
  if (points.length === 0) {
    return null
  }
  const longitudes = points.map((point) => point[0])
  const latitudes = points.map((point) => point[1])
  return [
    [Math.min(...longitudes), Math.min(...latitudes)],
    [Math.max(...longitudes), Math.max(...latitudes)],
  ]
}
