import { useSyncExternalStore } from 'react'
import { driverJson } from '../api/client'
import { isOpen } from '../offline/local'
import type { Stop } from '../api/types'

// The plan's arrival times are from the morning: once on the street the server estimates each stop again from where
// the truck is. The app asks for them every minute while the route is under way; without signal it keeps the last
// ones it got and, failing that, the planned time.

const EVERY_MS = 60_000

interface StopEta {
  stopId: string
  eta: string | null
}

let etas: ReadonlyMap<string, string> = new Map()
const listeners = new Set<() => void>()

function publish(next: ReadonlyMap<string, string>): void {
  etas = next
  listeners.forEach((listener) => listener())
}

// Each request and each loop gets a number: an answer that arrives after a newer request, or after the loop stopped,
// is dropped
let latest = 0
let running = 0

async function refresh(routeId: string, loop: number): Promise<void> {
  const request = ++latest
  try {
    const list = await driverJson<StopEta[]>(`/api/v1/driver/routes/${routeId}/etas`)
    if (request !== latest || loop !== running) {
      return
    }
    publish(new Map(list.filter((item) => item.eta).map((item) => [item.stopId, item.eta!])))
  } catch {
    // Without signal the last estimates stay
  }
}

/** Keeps the estimates of the route current while it is under way. */
export function startEtaLoop(routeId: string): () => void {
  const loop = ++running
  void refresh(routeId, loop)
  const timer = setInterval(() => void refresh(routeId, loop), EVERY_MS)
  const onOnline = () => void refresh(routeId, loop)
  window.addEventListener('online', onOnline)
  return () => {
    if (running === loop) {
      running++
    }
    clearInterval(timer)
    window.removeEventListener('online', onOnline)
    publish(new Map())
  }
}

function subscribe(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function useEtas(): ReadonlyMap<string, string> {
  return useSyncExternalStore(subscribe, () => etas)
}

/**
 * When the truck should reach a stop still to visit: the latest estimate, never earlier than now (an estimate that
 * already passed means "any moment"). A closed stop, or one with no estimate yet, keeps its planned time.
 */
export function expectedArrival(stop: Stop, estimates: ReadonlyMap<string, string>, now = Date.now()): string | null {
  const eta = isOpen(stop) ? estimates.get(stop.id) : undefined
  if (!eta) {
    return stop.plannedArrival
  }
  return new Date(eta).getTime() < now ? new Date(now).toISOString() : eta
}
