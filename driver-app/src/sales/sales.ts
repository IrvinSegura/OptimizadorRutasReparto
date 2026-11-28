import { ApiError, DeviceRevokedError, OfflineError, driverJson } from '../api/client'
import { db, nextSeq } from '../offline/db'

// The sales mode: a rep visits stores to take the next day's orders. Like the driver's actions, every order or
// "no order" is saved on the phone first and reaches the server under its own id, so sending it twice changes
// nothing; without signal it waits.

export type SalesVisitStatus = 'PENDING' | 'ORDERED' | 'NO_ORDER'

export interface SalesVisit {
  id: string
  /** Null for a store that did not fit the day; it can still be visited */
  sequence: number | null
  arrivesAt: string | null
  departsAt: string | null
  status: SalesVisitStatus
  noOrderReason: string | null
  orderId: string | null
  deliveryDate: string | null
  locationId: string
  customerId: string
  customerCode: string | null
  customerName: string | null
  label: string | null
  address: string | null
  point: { latitude: number; longitude: number } | null
  phone: string | null
  /** What the store will probably order, per capacity dimension in base units */
  expected: number[] | null
  confidence: string | null
}

export interface SalesRoute {
  id: string
  repId: string
  repName: string | null
  leavesAt: string | null
  returnsAt: string | null
  distanceMeters: number
  visits: SalesVisit[]
}

export interface SalesDay {
  date: string
  /** When the orders taken today are delivered */
  deliveryDate: string
  dimensions: string[]
  units: string[]
  route: SalesRoute | null
}

export interface SalesAction {
  id: string
  visitId: string
  type: 'ORDER' | 'NO_ORDER'
  quantities?: number[]
  notes?: string | null
  reason?: string | null
}

interface ActionResult {
  id: string
  status: 'APPLIED' | 'DUPLICATE' | 'REJECTED'
  message: string | null
  orderId: string | null
}

const EVERY_MS = 20_000
const NOT_A_REP = 'NOT_A_SALES_REP'

/**
 * Today's stores, or null when the person signed in is not a sales rep.
 *
 * @throws OfflineError without signal
 */
export async function fetchSalesDay(): Promise<SalesDay | null> {
  try {
    const day = await driverJson<SalesDay>('/api/v1/driver/sales/today')
    await db.meta.put({ key: 'salesDay', day, fetchedAt: new Date().toISOString() })
    await db.meta.put({ key: 'mode', mode: 'sales' })
    // What was sent for another day's visits is no longer needed to edit
    const today = new Set((day.route?.visits ?? []).map((visit) => visit.id))
    const stale = (await db.salesOutbox.where('state').equals('sent').toArray())
      .filter((item) => !today.has(item.action.visitId))
      .map((item) => item.id)
    await db.salesOutbox.bulkDelete(stale)
    return day
  } catch (error) {
    if (error instanceof ApiError && error.status === 404 && error.code === NOT_A_REP) {
      await db.meta.put({ key: 'mode', mode: 'driver' })
      return null
    }
    throw error
  }
}

/** Saves the order or "no order" on the phone and tries to send it at once. */
export async function recordSale(action: Omit<SalesAction, 'id'>): Promise<void> {
  const full: SalesAction = { ...action, id: crypto.randomUUID() }
  await db.salesOutbox.add({ id: full.id, seq: nextSeq(), action: full, state: 'pending' })
  void flushSales()
}

// The server takes at most 100 actions per batch
const SALES_PER_BATCH = 100

// Why the last send failed, for the screen; null once one goes through or there is simply no signal
let lastError: string | null = null
const errorListeners = new Set<() => void>()

function setLastError(message: string | null): void {
  if (message !== lastError) {
    lastError = message
    errorListeners.forEach((listener) => listener())
  }
}

export function salesError(): string | null {
  return lastError
}

export function onSalesError(listener: () => void): () => void {
  errorListeners.add(listener)
  return () => errorListeners.delete(listener)
}

let flushing: Promise<void> | null = null

/** Sends what is waiting, then refreshes the day. Errors stay in the queue for the next attempt. */
export function flushSales(): Promise<void> {
  flushing ??= send().finally(() => {
    flushing = null
  })
  return flushing
}

async function send(): Promise<void> {
  try {
    for (;;) {
      const pending = (await db.salesOutbox.where('state').equals('pending').sortBy('seq')).slice(0, SALES_PER_BATCH)
      if (pending.length === 0) {
        break
      }
      const { results } = await driverJson<{ results: ActionResult[] }>('/api/v1/driver/sales/actions:batch', {
        actions: pending.map((item) => item.action),
      })
      for (const result of results) {
        if (result.status === 'REJECTED') {
          await db.salesOutbox.update(result.id, { state: 'rejected', message: result.message })
        } else {
          await db.salesOutbox.update(result.id, { state: 'sent' })
        }
      }
      if (pending.length < SALES_PER_BATCH) {
        break
      }
    }
    await fetchSalesDay()
    setLastError(null)
  } catch (error) {
    if (error instanceof OfflineError) {
      setLastError(null)
    } else if (error instanceof DeviceRevokedError) {
      setLastError(error.message)
    } else {
      // Kept in the queue for the next attempt; the rep sees why it has not gone yet
      setLastError(`No se pudieron enviar las ventas: ${error instanceof Error ? error.message : String(error)}`)
    }
  }
}

/** Sends every so often and as soon as the signal comes back. */
export function startSalesLoop(): () => void {
  void flushSales()
  const timer = setInterval(() => void flushSales(), EVERY_MS)
  const online = () => void flushSales()
  window.addEventListener('online', online)
  return () => {
    clearInterval(timer)
    window.removeEventListener('online', online)
  }
}

/** The day as the rep sees it: what the server knows, with what is still waiting to reach it on top. */
export function composeSalesDay(day: SalesDay, pending: SalesAction[]): SalesDay {
  if (!day.route || pending.length === 0) {
    return day
  }
  const latest = new Map<string, SalesAction>()
  pending.forEach((action) => latest.set(action.visitId, action))
  return {
    ...day,
    route: {
      ...day.route,
      visits: day.route.visits.map((visit) => {
        const action = latest.get(visit.id)
        if (!action) {
          return visit
        }
        return {
          ...visit,
          status: action.type === 'ORDER' ? 'ORDERED' : 'NO_ORDER',
          noOrderReason: action.type === 'NO_ORDER' ? (action.reason ?? null) : null,
        }
      }),
    },
  }
}

/** The quantities the rep last entered for the visit, sent or not, to start an edit from them. */
export function lastQuantities(visitId: string, actions: SalesAction[]): number[] | null {
  const last = [...actions].reverse().find((item) => item.visitId === visitId)
  return last?.type === 'ORDER' ? (last.quantities ?? null) : null
}

/** Base units from what the rep types: 3.5 kg is 3500 g. */
export function toBase(value: number, factor: number): number {
  return Math.max(0, Math.round(value * factor))
}
