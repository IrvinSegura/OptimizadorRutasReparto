import { ApiError, DeviceRevokedError, OfflineError, driverJson, uploadFile } from '../api/client'
import { changeText, changesTitle, routeChanges } from '../route/changes'
import { cachedDay, db, nextSeq, pendingChanges, type QueuedAction, type StoredPing } from './db'
import { saveRouteMap } from './map-cache'
import { showLocalNotice } from '../device/push'
import type { ActionResult, ArrivalSuggestion, DriverAction, DriverDay, IngestResult } from '../api/types'

// Everything the driver does is saved on the phone first and reaches the server in this order: photos and
// signatures, then actions (each under its own id, so sending one twice changes nothing), then GPS points. Without
// signal it all waits; the next attempt picks up where the last one stopped.

// Refusals that sending again cannot change. Anything else (a 408 or 429 behind a shared Wi-Fi, a 5xx during a
// deploy, a failed sign-in) is retried on the next sync
const PERMANENT = new Set([400, 413, 415, 422])

export function isPermanent(error: unknown): boolean {
  return error instanceof ApiError && PERMANENT.has(error.status)
}

const ACTIONS_PER_BATCH = 100
const PINGS_PER_BATCH = 500
const EVERY_MS = 15_000

export interface SyncState {
  online: boolean
  syncing: boolean
  lastSyncAt: string | null
  error: string | null
  revoked: boolean
  suggestion: ArrivalSuggestion | null
}

let state: SyncState = {
  online: typeof navigator === 'undefined' ? true : navigator.onLine,
  syncing: false,
  lastSyncAt: null,
  error: null,
  revoked: false,
  suggestion: null,
}
const listeners = new Set<() => void>()

function update(changes: Partial<SyncState>): void {
  state = { ...state, ...changes }
  listeners.forEach((listener) => listener())
}

export function syncState(): SyncState {
  return state
}

export function onSyncState(listener: () => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function dismissSuggestion(): void {
  update({ suggestion: null })
}

/**
 * Saves an action on the phone and tries to send it at once.
 */
export async function enqueue(action: Omit<DriverAction, 'clientActionId' | 'deviceTime'>): Promise<void> {
  const full: DriverAction = { ...action, clientActionId: crypto.randomUUID(), deviceTime: new Date().toISOString() }
  await db.outbox.add({ id: full.clientActionId, seq: nextSeq(), action: full, state: 'pending' })
  void syncNow()
}

export async function saveFile(blob: Blob): Promise<string> {
  const id = crypto.randomUUID()
  await db.files.add({ id, blob, contentType: blob.type || 'image/jpeg', uploaded: 0 })
  return id
}

/** Drops a photo the driver took and then removed before saving the form. */
export async function discardFile(id: string): Promise<void> {
  await db.files.delete(id)
}

let running: Promise<void> | null = null
let again = false

/**
 * Sends whatever is waiting. Calls while a sync runs make it run once more at the end instead of in parallel.
 */
export function syncNow(): Promise<void> {
  if (running) {
    again = true
    return running
  }
  running = (async () => {
    do {
      again = false
      await syncOnce()
    } while (again)
  })().finally(() => {
    running = null
  })
  return running
}

async function syncOnce(): Promise<void> {
  update({ syncing: true })
  try {
    await uploadFiles()
    await sendActions()
    try {
      await sendPings()
    } catch (error) {
      // Points that cannot go yet stay queued, but never keep the driver from getting the route
      if (error instanceof DeviceRevokedError || error instanceof OfflineError) {
        throw error
      }
    }
    await refreshDay()
    update({ online: true, error: null, lastSyncAt: new Date().toISOString() })
  } catch (error) {
    if (error instanceof DeviceRevokedError) {
      update({ revoked: true, error: error.message })
    } else if (error instanceof OfflineError) {
      update({ online: false, error: error.message })
    } else {
      update({ error: error instanceof Error ? error.message : String(error) })
    }
  } finally {
    update({ syncing: false })
  }
}

async function uploadFiles(): Promise<void> {
  const waiting = await db.files.where('uploaded').equals(0).toArray()
  for (const file of waiting) {
    try {
      await uploadFile(file.id, file.blob, file.contentType)
      await db.files.update(file.id, { uploaded: 1 })
    } catch (error) {
      if (isPermanent(error)) {
        // Not an image the server takes: the actions using it can never be applied
        await db.files.update(file.id, { uploaded: -1 })
        await rejectUsersOf(file.id, (error as Error).message)
      } else {
        throw error
      }
    }
  }
}

async function rejectUsersOf(fileId: string, message: string): Promise<void> {
  const pending = await db.outbox.where('state').equals('pending').toArray()
  for (const queued of pending) {
    if (filesOf(queued.action).includes(fileId)) {
      await db.outbox.update(queued.id, { state: 'rejected', code: 'FILE_REJECTED', message })
    }
  }
}

function filesOf(action: DriverAction): string[] {
  return [...(action.photoIds ?? []), ...(action.signatureId ? [action.signatureId] : [])]
}

/**
 * What to do with a queued action once the server answered: drop it, keep it to show why it was refused, or send it
 * again later.
 */
export function settle(result: ActionResult): Pick<QueuedAction, 'state' | 'code' | 'message'> | 'done' | 'retry' {
  switch (result.result) {
    case 'APPLIED':
      return 'done'
    case 'DUPLICATE':
      return result.original === 'REJECTED'
        ? { state: 'rejected', code: result.code, message: 'El servidor ya lo había rechazado' }
        : 'done'
    case 'REJECTED':
      return { state: 'rejected', code: result.code, message: result.message }
    case 'RETRY':
      return 'retry'
  }
}

async function sendActions(): Promise<void> {
  for (;;) {
    const pending = await db.outbox.where('state').equals('pending').sortBy('seq')
    // An action goes only once its files are up; later ones wait behind it so the server sees them in order
    const uploaded = new Set((await db.files.where('uploaded').equals(1).primaryKeys()) as string[])
    const stored = new Set((await db.files.toCollection().primaryKeys()) as string[])
    const ready: QueuedAction[] = []
    let missing = false
    for (const queued of pending) {
      const files = filesOf(queued.action)
      // Its photo is gone from the phone (storage cleared): it can never go, and must not hold up the rest
      if (files.some((id) => !stored.has(id))) {
        await db.outbox.update(queued.id, {
          state: 'rejected',
          code: 'FILE_MISSING',
          message: 'La foto o la firma ya no está en el teléfono',
        })
        missing = true
        continue
      }
      if (!files.every((id) => uploaded.has(id)) || ready.length === ACTIONS_PER_BATCH) {
        break
      }
      ready.push(queued)
    }
    if (ready.length === 0) {
      if (missing) {
        continue
      }
      return
    }
    const results = await sendBatch(ready)
    let retried = false
    await db.transaction('rw', db.outbox, db.files, async () => {
      for (const result of results) {
        const outcome = settle(result)
        if (outcome === 'done') {
          const queued = await db.outbox.get(result.clientActionId)
          await db.outbox.delete(result.clientActionId)
          if (queued) {
            await db.files.bulkDelete(filesOf(queued.action))
          }
        } else if (outcome === 'retry') {
          retried = true
        } else {
          await db.outbox.update(result.clientActionId, outcome)
        }
      }
    })
    if (retried || ready.length < ACTIONS_PER_BATCH) {
      return
    }
  }
}

// The server refuses a whole batch with 400 when one action cannot be read (a number out of range): then each goes
// alone, and only the one it refuses is marked, so one bad action never blocks the queue
async function sendBatch(ready: QueuedAction[]): Promise<ActionResult[]> {
  const post = (batch: QueuedAction[]) =>
    driverJson<{ results: ActionResult[] }>('/api/v1/driver/actions:batch', {
      actions: batch.map((queued) => queued.action),
    }).then((answer) => answer.results)
  try {
    return await post(ready)
  } catch (error) {
    if (!(error instanceof ApiError && error.status === 400)) {
      throw error
    }
  }
  const results: ActionResult[] = []
  for (const queued of ready) {
    try {
      results.push(...(await post([queued])))
    } catch (error) {
      if (!(error instanceof ApiError && error.status === 400)) {
        throw error
      }
      results.push({ clientActionId: queued.id, result: 'REJECTED', original: null, code: 'INVALID_ACTION', message: error.message })
    }
  }
  return results
}

async function sendPings(): Promise<void> {
  let suggestion: ArrivalSuggestion | null = null
  for (;;) {
    const batch = await db.pings.orderBy('recordedAt').limit(PINGS_PER_BATCH).toArray()
    if (batch.length === 0) {
      break
    }
    const routeId = batch[0].routeId
    const sameRoute = batch.filter((ping) => ping.routeId === routeId)
    try {
      const result = await driverJson<IngestResult>('/api/v1/driver/locations:batch', {
        routeId,
        points: sameRoute.map(pointOf),
      })
      suggestion = result.suggestedArrival ?? suggestion
    } catch (error) {
      if (!(error instanceof ApiError) || !isPermanent(error) && error.status !== 409 && error.status !== 403 && error.status !== 404) {
        throw error
      }
      // 409: the route has not started on the server yet. While its START_ROUTE waits in the queue the points wait
      // too; once that was refused they will never be taken
      if (error.status === 409) {
        const startWaiting = await db.outbox
          .where('state')
          .equals('pending')
          .filter((queued) => queued.action.kind === 'START_ROUTE' && queued.action.routeId === routeId)
          .count()
        if (startWaiting > 0) {
          throw error
        }
      }
      // Any other refusal will not change by sending them again
    }
    await db.pings.bulkDelete(sameRoute.map((ping) => ping.id!))
    if (batch.length < PINGS_PER_BATCH) {
      break
    }
  }
  if (suggestion) {
    update({ suggestion })
  }
}

function pointOf(ping: StoredPing) {
  return {
    recordedAt: ping.recordedAt,
    latitude: ping.latitude,
    longitude: ping.longitude,
    accuracy: ping.accuracy,
    speed: ping.speed,
    heading: ping.heading,
    battery: ping.battery,
  }
}

// The last changes kept for the driver to read; older ones are already on the screen
const MAX_CHANGES = 12

async function refreshDay(): Promise<void> {
  const day = await driverJson<DriverDay>('/api/v1/driver/routes/today')
  const changes = await db.transaction('rw', db.meta, async () => {
    const before = await cachedDay()
    const found = routeChanges(before?.day, day)
    await db.meta.put({ key: 'day', day, fetchedAt: new Date().toISOString() })
    if (found.length > 0) {
      const waiting = (await pendingChanges())?.changes ?? []
      await db.meta.put({ key: 'changes', changes: [...waiting, ...found].slice(-MAX_CHANGES), at: new Date().toISOString() })
    }
    return found
  })
  // The route's map, for the places without signal; in the background, it never holds up the route
  if (day.route) {
    void saveRouteMap(day.route).catch(() => undefined)
  }
  // Out of sight (another app in front, the phone in a pocket): the phone itself says it
  if (changes.length > 0 && document.visibilityState === 'hidden') {
    void showLocalNotice(changesTitle(changes), changes.map(changeText).join('. '))
  }
}

/** The driver saw what changed; the office learns it with the next sync. */
export async function acknowledgeChanges(): Promise<void> {
  await db.meta.delete('changes')
  const routeId = (await cachedDay())?.day.route?.id
  if (routeId) {
    await enqueue({ kind: 'SEE_CHANGES', routeId })
  }
}

/**
 * Keeps syncing in the background: every few seconds, and at once when the signal comes back.
 */
export function startSyncLoop(): () => void {
  const onOnline = () => {
    update({ online: true })
    void syncNow()
  }
  const onOffline = () => update({ online: false })
  // A notice from the server (public/push-sw.js) means the route changed: download it now
  const onWorkerMessage = (event: MessageEvent) => {
    if ((event.data as { type?: string } | null)?.type === 'route-changed') {
      void syncNow()
    }
  }
  // Back in front after a while: the timers were paused, catch up at once
  const onVisible = () => document.visibilityState === 'visible' && void syncNow()
  window.addEventListener('online', onOnline)
  window.addEventListener('offline', onOffline)
  navigator.serviceWorker?.addEventListener('message', onWorkerMessage)
  document.addEventListener('visibilitychange', onVisible)
  const timer = setInterval(() => void syncNow(), EVERY_MS)
  void syncNow()
  return () => {
    window.removeEventListener('online', onOnline)
    window.removeEventListener('offline', onOffline)
    navigator.serviceWorker?.removeEventListener('message', onWorkerMessage)
    document.removeEventListener('visibilitychange', onVisible)
    clearInterval(timer)
  }
}
