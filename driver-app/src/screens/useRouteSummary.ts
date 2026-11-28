import type { DriverRoute } from '../api/types'
import { isOpen } from '../offline/local'

/**
 * The numbers of the day's route: how many stops are closed, the money still to collect and already collected, and
 * the stop the driver is at or heads to next.
 */
export function useRouteSummary(route: DriverRoute) {
  const closed = route.stops.filter((stop) => !isOpen(stop)).length
  const total = route.stops.length
  const percent = total ? Math.round((closed / total) * 100) : 0
  const due = route.stops.filter(isOpen).reduce((sum, stop) => sum + stop.amountDueCents, 0)
  const collected = route.stops.reduce((sum, stop) => sum + (stop.proof?.amountCollectedCents ?? 0), 0)
  // Where the driver is: the stop they arrived at, else the first pending one, while the route is running
  const next =
    route.status === 'STARTED'
      ? (route.stops.find((stop) => stop.status === 'ARRIVED') ?? route.stops.find((stop) => stop.status === 'PENDING'))
      : undefined
  return { closed, total, percent, due, collected, next }
}

export type RouteSummary = ReturnType<typeof useRouteSummary>
