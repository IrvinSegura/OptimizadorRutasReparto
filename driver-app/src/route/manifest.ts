import type { DriverRoute, Stop } from '../api/types'

// What goes on the vehicle and in what order: the last stop's goods first, so they end up at the back and the first
// stop's are by the door. Cancelled stops and the ones already closed carry nothing

export interface LoadItem {
  /** 1 is the first thing to put on the vehicle */
  position: number
  stop: Stop
}

export function loadOrder(route: DriverRoute): LoadItem[] {
  return route.stops
    .filter((stop) => stop.status === 'PENDING' || stop.status === 'ARRIVED')
    .filter((stop) => stop.delivery.some((value) => value > 0) || stop.orders.length > 0)
    .sort((a, b) => b.sequence - a.sequence)
    .map((stop, index) => ({ position: index + 1, stop }))
}

/** The sum of each capacity dimension over the items, in the same order as the stops' quantities. */
export function totals(items: LoadItem[], field: 'delivery' | 'pickup'): number[] {
  const sums: number[] = []
  for (const { stop } of items) {
    stop[field].forEach((value, index) => {
      sums[index] = (sums[index] ?? 0) + value
    })
  }
  return sums
}

/** Ticks or unticks a stop, keeping only the ids still on the list. */
export function toggle(loaded: string[], stopId: string, items: LoadItem[]): string[] {
  const valid = new Set(items.map((item) => item.stop.id))
  const next = loaded.includes(stopId) ? loaded.filter((id) => id !== stopId) : [...loaded, stopId]
  return next.filter((id) => valid.has(id))
}
