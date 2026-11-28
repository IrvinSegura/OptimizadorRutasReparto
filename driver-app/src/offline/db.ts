import Dexie, { type EntityTable } from 'dexie'
import type { RouteChange } from '../route/changes'
import type { SalesAction, SalesDay } from '../sales/sales'
import type { DriverAction, DriverDay } from '../api/types'

/**
 * The phone linked to a driver. The secret and the PIN together sign in again when the token expires; the PIN's hash
 * lets the app unlock without signal.
 */
export interface Device {
  key: 'device'
  organizationId: string
  driverId: string
  driverName: string
  deviceId: string
  deviceSecret: string
  pinHash: string
  pinSalt: string
  failedPins: number
  /** The installed app's API server (from the activation link); absent in the browser */
  server?: string
}

export interface Token {
  key: 'token'
  accessToken: string
  expiresAt: string
}

export interface CachedDay {
  key: 'day'
  day: DriverDay
  fetchedAt: string
}

/**
 * What the office changed on the route that the driver has not acknowledged yet.
 */
export interface PendingChanges {
  key: 'changes'
  changes: RouteChange[]
  at: string
}

/**
 * The stops whose goods the driver already put on the vehicle, ticked on the load screen. Only for one route: a new
 * route starts empty.
 */
export interface LoadedStops {
  key: 'loaded'
  routeId: string
  stopIds: string[]
}

/**
 * The map of the route kept for use without signal: which route and area (see mapCache.areaKey), and how many files
 * were saved.
 */
export interface SavedMap {
  key: 'map'
  area: string
  files: number
  at: string
}

/** Whether the person signed in drives or visits stores to take orders, found out on the first sync. */
export interface Mode {
  key: 'mode'
  mode: 'driver' | 'sales'
}

export interface CachedSalesDay {
  key: 'salesDay'
  day: SalesDay
  fetchedAt: string
}

export type Meta = Device | Token | CachedDay | PendingChanges | LoadedStops | SavedMap | Mode | CachedSalesDay

// Dexie cannot type a table of mixed rows; the helpers below give each key its shape
type MetaRow = { key: Meta['key'] } & Record<string, unknown>

/**
 * An action waiting to reach the server, or one the server refused and the driver has not seen yet.
 */
export interface QueuedAction {
  id: string
  seq: number
  action: DriverAction
  state: 'pending' | 'rejected'
  code?: string | null
  message?: string | null
}

/**
 * A photo or signature, kept until the action that uses it is on the server.
 */
export interface StoredFile {
  id: string
  blob: Blob
  contentType: string
  // 0 waiting, 1 on the server, -1 refused by the server
  uploaded: 0 | 1 | -1
}

/**
 * An order or "no order" of a sales rep: waiting to reach the server, refused by it, or sent (kept for the day, to
 * edit the order from what was sent).
 */
export interface QueuedSale {
  id: string
  seq: number
  action: SalesAction
  state: 'pending' | 'rejected' | 'sent'
  message?: string | null
}

export interface StoredPing {
  id?: number
  routeId: string
  recordedAt: string
  latitude: number
  longitude: number
  accuracy: number | null
  speed: number | null
  heading: number | null
  battery: number | null
}

export const db = new Dexie('route-planner-driver') as Dexie & {
  meta: EntityTable<MetaRow, 'key'>
  outbox: EntityTable<QueuedAction, 'id'>
  files: EntityTable<StoredFile, 'id'>
  pings: EntityTable<StoredPing, 'id'>
  salesOutbox: EntityTable<QueuedSale, 'id'>
}

db.version(1).stores({
  meta: 'key',
  outbox: 'id, seq, state',
  files: 'id, uploaded',
  pings: '++id, routeId, recordedAt',
})

db.version(2).stores({
  salesOutbox: 'id, seq, state',
})

export async function device(): Promise<Device | undefined> {
  return (await db.meta.get('device')) as unknown as Device | undefined
}

export async function token(): Promise<Token | undefined> {
  return (await db.meta.get('token')) as unknown as Token | undefined
}

export async function cachedDay(): Promise<CachedDay | undefined> {
  return (await db.meta.get('day')) as unknown as CachedDay | undefined
}

export async function pendingChanges(): Promise<PendingChanges | undefined> {
  return (await db.meta.get('changes')) as unknown as PendingChanges | undefined
}

/** The stops already loaded on this route; empty for any other route. */
export async function loadedStops(routeId: string): Promise<string[]> {
  const row = (await db.meta.get('loaded')) as unknown as LoadedStops | undefined
  return row?.routeId === routeId ? row.stopIds : []
}

export async function setLoaded(routeId: string, stopIds: string[]): Promise<void> {
  await db.meta.put({ key: 'loaded', routeId, stopIds })
}

export async function mode(): Promise<Mode | undefined> {
  return (await db.meta.get('mode')) as Mode | undefined
}

export async function cachedSalesDay(): Promise<CachedSalesDay | undefined> {
  return (await db.meta.get('salesDay')) as CachedSalesDay | undefined
}

export async function savedMap(): Promise<SavedMap | undefined> {
  return (await db.meta.get('map')) as unknown as SavedMap | undefined
}

let sequence = 0

/**
 * Orders actions as the driver did them, even several in the same millisecond.
 */
export function nextSeq(): number {
  sequence = (sequence + 1) % 1000
  return Date.now() * 1000 + sequence
}
