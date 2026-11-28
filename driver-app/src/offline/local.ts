import type { DriverAction, DriverDay, DriverRoute, OrderOutcome, RouteBreak, Stop, StopStatus } from '../api/types'

// What the driver sees is the server's day with every action still queued applied on top, so the app moves on
// without signal exactly as it will once the server has them

export const OPEN: StopStatus[] = ['PENDING', 'ARRIVED', 'SKIPPED']

export function isOpen(stop: Stop): boolean {
  return OPEN.includes(stop.status)
}

function deliveredStatus(outcomes: OrderOutcome[]): { status: StopStatus; failed: boolean } {
  if (outcomes.length > 0 && outcomes.every((outcome) => outcome === 'REJECTED')) {
    return { status: 'FAILED', failed: true }
  }
  if (outcomes.some((outcome) => outcome !== 'DELIVERED')) {
    return { status: 'PARTIALLY_DELIVERED', failed: false }
  }
  return { status: 'DELIVERED', failed: false }
}

function applyToStop(stop: Stop, action: DriverAction): Stop {
  const at = action.deviceTime
  switch (action.kind) {
    case 'ARRIVE':
      return stop.status === 'PENDING' || stop.status === 'SKIPPED' ? { ...stop, status: 'ARRIVED', arrivedAt: at } : stop
    case 'SKIP':
      return stop.status === 'PENDING' || stop.status === 'ARRIVED' ? { ...stop, status: 'SKIPPED' } : stop
    case 'DELIVER': {
      if (!isOpen(stop)) {
        return stop
      }
      const results = new Map((action.orders ?? []).map((order) => [order.orderId, order]))
      const orders = stop.orders.map((order) => {
        const result = results.get(order.orderId)
        return { ...order, outcome: result?.outcome ?? 'DELIVERED', reason: result?.reason ?? null }
      })
      const { status, failed } = deliveredStatus(orders.map((order) => order.outcome))
      return {
        ...stop,
        status,
        arrivedAt: stop.arrivedAt ?? at,
        completedAt: at,
        failureReason: failed ? 'ORDER_REJECTED' : null,
        orders,
        proof: {
          receivedBy: action.receivedBy ?? null,
          photos: action.photoIds?.length ?? 0,
          signed: Boolean(action.signatureId),
          returnedContainers: action.returnedContainers ?? 0,
          amountCollectedCents: action.amountCollectedCents ?? 0,
          paymentMethod: action.paymentMethod ?? null,
          distanceToCustomerMeters: null,
          outsideGeofence: false,
          recordedAt: at,
          reviewedAt: null,
        },
      }
    }
    case 'FAIL':
      return isOpen(stop)
        ? { ...stop, status: 'FAILED', completedAt: at, failureReason: action.reason ?? 'OTHER', failureNotes: action.notes ?? null }
        : stop
    default:
      return stop
  }
}

/**
 * The day after one more action, as the server will apply it. Actions that do not fit the current state change
 * nothing, as on the server.
 */
export function applyAction(day: DriverDay, action: DriverAction): DriverDay {
  const route = day.route
  if (!route || route.id !== action.routeId) {
    return day
  }
  switch (action.kind) {
    case 'START_ROUTE':
      return route.status === 'ASSIGNED'
        ? { ...day, route: { ...route, status: 'STARTED', startedAt: action.deviceTime, odometerStartKm: action.odometerKm ?? null } }
        : day
    case 'CLOSE_CASH':
      return { ...day, route: { ...route, cashCountedCents: action.cashCountedCents ?? null } }
    case 'COMPLETE_ROUTE':
      return route.status === 'STARTED' && !route.stops.some(isOpen)
        ? {
            ...day,
            route: {
              ...route,
              status: 'COMPLETED',
              completedAt: action.deviceTime,
              breaks: endBreaks(route.breaks ?? [], action.deviceTime),
            },
          }
        : day
    case 'START_BREAK':
      return route.status === 'STARTED' && !openBreak(route)
        ? { ...day, route: { ...route, breaks: [...(route.breaks ?? []), { startedAt: action.deviceTime, endedAt: null }] } }
        : day
    case 'END_BREAK':
      return { ...day, route: { ...route, breaks: endBreaks(route.breaks ?? [], action.deviceTime) } }
    case 'REPORT_INCIDENT':
    case 'SEE_CHANGES':
      return day
    default:
      return {
        ...day,
        route: { ...route, stops: route.stops.map((stop) => (stop.id === action.stopId ? applyToStop(stop, action) : stop)) },
      }
  }
}

// As the server does: a break never ends before it started
function endBreaks(breaks: RouteBreak[], at: string): RouteBreak[] {
  return breaks.map((pause) =>
    pause.endedAt === null ? { ...pause, endedAt: at < pause.startedAt ? pause.startedAt : at } : pause,
  )
}

/** The break the driver is on, if any. */
export function openBreak(route: DriverRoute): RouteBreak | null {
  return (route.breaks ?? []).find((pause) => pause.endedAt === null) ?? null
}

export function composeDay(server: DriverDay, pending: DriverAction[]): DriverDay {
  return pending.reduce(applyAction, server)
}

/**
 * The stop to drive to: the one the driver is at, else the first pending, else one skipped earlier.
 */
export function nextStop(day: DriverDay): Stop | null {
  const stops = day.route?.stops ?? []
  return (
    stops.find((stop) => stop.status === 'ARRIVED') ??
    stops.find((stop) => stop.status === 'PENDING') ??
    stops.find((stop) => stop.status === 'SKIPPED') ??
    null
  )
}

export function distanceMeters(a: { latitude: number; longitude: number }, b: { latitude: number; longitude: number }): number {
  const radians = Math.PI / 180
  const dLat = (b.latitude - a.latitude) * radians
  const dLon = (b.longitude - a.longitude) * radians
  const h =
    Math.sin(dLat / 2) ** 2 + Math.cos(a.latitude * radians) * Math.cos(b.latitude * radians) * Math.sin(dLon / 2) ** 2
  return 2 * 6_371_000 * Math.asin(Math.sqrt(h))
}

/**
 * A pending stop the phone is inside the geofence of, nearest first; works without signal.
 */
export function stopWithin(day: DriverDay, position: { latitude: number; longitude: number }): Stop | null {
  if (day.route?.status !== 'STARTED' || day.route.stops.some((stop) => stop.status === 'ARRIVED')) {
    return null
  }
  const radius = day.settings.geofenceRadiusMeters
  let best: Stop | null = null
  let bestDistance = Infinity
  for (const stop of day.route.stops) {
    const distance = distanceMeters(position, stop.point)
    if (stop.status === 'PENDING' && distance <= radius && distance < bestDistance) {
      best = stop
      bestDistance = distance
    }
  }
  return best
}
