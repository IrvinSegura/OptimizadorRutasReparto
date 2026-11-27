import type { RouteSummary, StopEtaView, StopView } from '../api/types'
import { locale, tr } from '../lib/i18n'

export interface TimeBreakdown {
  /** Seconds, all from the plan */
  driving: number
  service: number
  waiting: number
  total: number
}

const seconds = (from: string, to: string) => (new Date(to).getTime() - new Date(from).getTime()) / 1000

/**
 * How the planned day splits: time at the customers' doors, time waiting for a window to open, and the rest behind
 * the wheel (including the way back to the depot).
 */
export function timeBreakdown(route: RouteSummary, stops: StopView[]): TimeBreakdown {
  if (!route.plannedStart || !route.plannedEnd) {
    return { driving: 0, service: 0, waiting: 0, total: 0 }
  }
  const total = Math.max(0, seconds(route.plannedStart, route.plannedEnd))
  let service = 0
  let waiting = 0
  for (const stop of stops) {
    if (stop.status === 'CANCELLED') {
      continue
    }
    service += stop.serviceSeconds
    if (stop.plannedArrival && stop.plannedDeparture) {
      // Departure is arrival + any wait for the window + the service itself
      waiting += Math.max(0, seconds(stop.plannedArrival, stop.plannedDeparture) - stop.serviceSeconds)
    }
  }
  return { driving: Math.max(0, total - service - waiting), service, waiting, total }
}

/**
 * Minutes the route runs off its plan; positive is late. While it runs, the next open stop's estimate against its
 * planned arrival; once finished, the actual end against the planned one. Null when there is nothing to compare.
 */
export function minutesOffPlan(route: RouteSummary, stops: StopView[], etas: StopEtaView[]): number | null {
  if (route.status === 'COMPLETED' && route.completedAt && route.plannedEnd) {
    return Math.round(seconds(route.plannedEnd, route.completedAt) / 60)
  }
  if (route.status !== 'STARTED') {
    return null
  }
  const byStop = new Map(etas.map((eta) => [eta.stopId, eta]))
  const next = stops.find((stop) => stop.id === route.nextStopId)
  const eta = next ? byStop.get(next.id)?.eta : null
  if (next?.plannedArrival && eta) {
    return Math.round(seconds(next.plannedArrival, eta) / 60)
  }
  return null
}

export type StopFilter = 'all' | 'open' | 'closed'

const OPEN = new Set(['PENDING', 'ARRIVED', 'SKIPPED'])

export function isOpen(stop: StopView): boolean {
  return OPEN.has(stop.status)
}

export function filterStops(stops: StopView[], filter: StopFilter): StopView[] {
  const visible = stops.filter((stop) => stop.status !== 'CANCELLED' || filter === 'all')
  return filter === 'all' ? visible : visible.filter((stop) => isOpen(stop) === (filter === 'open'))
}

export function timeOf(iso: string | null | undefined): string {
  return iso ? new Date(iso).toLocaleTimeString(locale, { hour: '2-digit', minute: '2-digit' }) : '—'
}

/** "09:00–13:00 · 16:00–18:00", or "Todo el día". */
export function windowText(stop: StopView): string {
  return stop.windows.length === 0
    ? tr('Todo el día', 'All day')
    : stop.windows.map((window) => `${window.opens.slice(0, 5)}–${window.closes.slice(0, 5)}`).join(' · ')
}
