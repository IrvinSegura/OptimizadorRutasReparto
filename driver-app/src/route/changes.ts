import type { DriverDay } from '../api/types'

// What the office changed on the route since the phone last downloaded it, in the driver's words. The sync compares
// each new download with the last one; the app shows what changed until the driver says they saw it

export type RouteChange =
  | { kind: 'NEW_ROUTE'; vehicleName: string; stops: number }
  | { kind: 'ADDED'; stopId: string; customerName: string }
  | { kind: 'REMOVED'; stopId: string; customerName: string }
  | { kind: 'NOTE'; stopId: string; customerName: string; note: string }
  | { kind: 'REORDERED' }

/**
 * The changes between two downloads of the day. Nothing on the first download, nor for what the driver did.
 */
export function routeChanges(before: DriverDay | null | undefined, after: DriverDay): RouteChange[] {
  const old = before?.route
  const now = after.route
  if (!before || !now || before.serviceDate !== after.serviceDate) {
    return []
  }
  if (!old || old.id !== now.id) {
    return [{ kind: 'NEW_ROUTE', vehicleName: now.vehicleName, stops: now.stops.length }]
  }
  const changes: RouteChange[] = []
  const previous = new Map(old.stops.map((stop) => [stop.id, stop]))
  const current = new Set(now.stops.map((stop) => stop.id))
  for (const stop of now.stops) {
    const was = previous.get(stop.id)
    if (!was) {
      changes.push({ kind: 'ADDED', stopId: stop.id, customerName: stop.customerName })
    } else if (stop.notes.length > was.notes.length) {
      for (const note of stop.notes.slice(was.notes.length)) {
        changes.push({ kind: 'NOTE', stopId: stop.id, customerName: stop.customerName, note })
      }
    }
  }
  for (const stop of old.stops) {
    if (!current.has(stop.id)) {
      changes.push({ kind: 'REMOVED', stopId: stop.id, customerName: stop.customerName })
    }
  }
  // The order of the stops both downloads share; a stop added or removed already says the route changed
  const kept = (ids: string[]) => ids.filter((id) => previous.has(id) && current.has(id))
  const oldOrder = kept([...old.stops].sort((a, b) => a.sequence - b.sequence).map((stop) => stop.id))
  const newOrder = kept([...now.stops].sort((a, b) => a.sequence - b.sequence).map((stop) => stop.id))
  if (oldOrder.join() !== newOrder.join()) {
    changes.push({ kind: 'REORDERED' })
  }
  return changes
}

export function changeText(change: RouteChange): string {
  switch (change.kind) {
    case 'NEW_ROUTE':
      return `Tienes una ruta nueva: ${change.vehicleName}, ${change.stops === 1 ? '1 parada' : `${change.stops} paradas`}`
    case 'ADDED':
      return `La oficina agregó a ${change.customerName}`
    case 'REMOVED':
      return `Ya no vas a ${change.customerName}`
    case 'NOTE':
      return `${change.customerName}: ${change.note}`
    case 'REORDERED':
      return 'Cambió el orden de tus paradas'
  }
}

export function changesTitle(changes: RouteChange[]): string {
  return changes.length === 1 && changes[0].kind === 'NOTE' ? 'Aviso de un cliente' : 'La oficina cambió tu ruta'
}
