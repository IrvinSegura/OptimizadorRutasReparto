import 'fake-indexeddb/auto'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { rememberPin } from '../api/client'
import { db } from './db'
import { enqueue, saveFile, settle, syncNow, syncState } from './sync'
import type { ActionResult, DriverAction } from '../api/types'

const day = { serviceDate: '2026-11-11', settings: {}, route: null }

interface Server {
  online: boolean
  applied: Set<string>
  batches: DriverAction[][]
  files: string[]
}

// A small stand-in for the API: applies each action id once and answers DUPLICATE after that
function fakeServer(): Server {
  const server: Server = { online: true, applied: new Set(), batches: [], files: [] }
  vi.stubGlobal('fetch', async (url: string, init: RequestInit = {}) => {
    if (!server.online) {
      throw new TypeError('Failed to fetch')
    }
    const json = (body: unknown) => new Response(JSON.stringify(body), { status: 200 })
    if (url.startsWith('/api/v1/driver/files/')) {
      server.files.push(url.split('/').pop()!)
      return new Response(null, { status: 204 })
    }
    if (url === '/api/v1/driver/actions:batch') {
      const { actions } = JSON.parse(String(init.body)) as { actions: DriverAction[] }
      server.batches.push(actions)
      const results: ActionResult[] = actions.map((action) => {
        if (action.photoIds?.some((id) => !server.files.includes(id))) {
          return { clientActionId: action.clientActionId, result: 'RETRY', original: null, code: 'FILE_NOT_UPLOADED', message: null }
        }
        const duplicate = server.applied.has(action.clientActionId)
        server.applied.add(action.clientActionId)
        return duplicate
          ? { clientActionId: action.clientActionId, result: 'DUPLICATE', original: 'APPLIED', code: null, message: null }
          : { clientActionId: action.clientActionId, result: 'APPLIED', original: null, code: null, message: null }
      })
      return json({ results })
    }
    if (url === '/api/v1/driver/locations:batch') {
      return json({ accepted: 1, suggestedArrival: null })
    }
    if (url === '/api/v1/driver/routes/today') {
      return json(day)
    }
    return new Response(null, { status: 404 })
  })
  return server
}

beforeEach(async () => {
  await db.delete()
  await db.open()
  await db.meta.put({ key: 'token', accessToken: 'token', expiresAt: new Date(Date.now() + 3_600_000).toISOString() })
  rememberPin('4826')
})

afterEach(() => {
  vi.unstubAllGlobals()
})

describe('the outbox', () => {
  it('keeps everything without signal and sends it once when the signal returns', async () => {
    const server = fakeServer()
    server.online = false
    const photo = await saveFile(new Blob(['jpeg'], { type: 'image/jpeg' }))
    await enqueue({ kind: 'START_ROUTE', routeId: 'r1' })
    await enqueue({ kind: 'DELIVER', routeId: 'r1', stopId: 's1', photoIds: [photo] })
    await db.pings.add({ routeId: 'r1', recordedAt: new Date().toISOString(), latitude: 25.6, longitude: -100.3, accuracy: 5, speed: 0, heading: null, battery: 80 })
    await syncNow()

    expect(syncState().online).toBe(false)
    expect(await db.outbox.count()).toBe(2)
    expect(await db.pings.count()).toBe(1)

    server.online = true
    await syncNow()

    expect(syncState().online).toBe(true)
    expect(server.files).toEqual([photo])
    expect(server.applied.size).toBe(2)
    expect(await db.outbox.count()).toBe(0)
    expect(await db.pings.count()).toBe(0)
    // The photo is no longer needed once its delivery is on the server
    expect(await db.files.count()).toBe(0)
  })

  it('treats an answer lost on the way back as done when the server says it already had it', async () => {
    const server = fakeServer()
    await enqueue({ kind: 'START_ROUTE', routeId: 'r1' })
    await syncNow()
    const sent = server.batches[0][0]

    // The phone never saw the answer and sends the same action again
    await db.outbox.add({ id: sent.clientActionId, seq: 1, action: sent, state: 'pending' })
    await syncNow()

    expect(server.applied.size).toBe(1)
    expect(await db.outbox.count()).toBe(0)
  })
})

describe('refusals', () => {
  it('keeps a photo the server refused with 429 and sends it later', async () => {
    const server = fakeServer()
    const real = globalThis.fetch
    let busy = true
    vi.stubGlobal('fetch', async (url: string, init?: RequestInit) =>
      busy && url.startsWith('/api/v1/driver/files/')
        ? new Response(JSON.stringify({ code: 'RATE_LIMITED' }), { status: 429 })
        : real(url, init),
    )
    const photo = await saveFile(new Blob(['jpeg'], { type: 'image/jpeg' }))
    await enqueue({ kind: 'DELIVER', routeId: 'r1', stopId: 's1', photoIds: [photo] })
    await syncNow()

    expect((await db.files.get(photo))?.uploaded).toBe(0)
    expect((await db.outbox.toArray())[0].state).toBe('pending')

    busy = false
    await syncNow()
    expect(server.files).toContain(photo)
    expect(await db.outbox.count()).toBe(0)
  })

  it('sends the actions one by one when the batch is refused and marks only the bad one', async () => {
    const server = fakeServer()
    const real = globalThis.fetch
    vi.stubGlobal('fetch', async (url: string, init?: RequestInit) => {
      if (url === '/api/v1/driver/actions:batch' && String(init?.body).includes('"odometerKm":99999999999')) {
        return new Response(JSON.stringify({ code: 'MALFORMED_REQUEST' }), { status: 400 })
      }
      return real(url, init)
    })
    await enqueue({ kind: 'START_ROUTE', routeId: 'r1', odometerKm: 99999999999 })
    await enqueue({ kind: 'ARRIVE', routeId: 'r1', stopId: 's1' })
    await syncNow()

    const left = await db.outbox.toArray()
    expect(left).toHaveLength(1)
    expect(left[0]).toMatchObject({ state: 'rejected', code: 'INVALID_ACTION' })
    expect(server.applied.size).toBe(1)
  })

  it('never blocks the queue on a photo that is no longer on the phone', async () => {
    fakeServer()
    await enqueue({ kind: 'DELIVER', routeId: 'r1', stopId: 's1', photoIds: ['gone'] })
    await enqueue({ kind: 'ARRIVE', routeId: 'r1', stopId: 's2' })
    await syncNow()

    const left = await db.outbox.toArray()
    expect(left).toHaveLength(1)
    expect(left[0]).toMatchObject({ state: 'rejected', code: 'FILE_MISSING' })
  })
})

describe('settle', () => {
  const base = { clientActionId: 'a', original: null, code: null, message: null }

  it('keeps refused actions so the driver sees why, and retries the rest', () => {
    expect(settle({ ...base, result: 'APPLIED' })).toBe('done')
    expect(settle({ ...base, result: 'DUPLICATE', original: 'APPLIED' })).toBe('done')
    expect(settle({ ...base, result: 'RETRY', code: 'SERVER_ERROR' })).toBe('retry')
    expect(settle({ ...base, result: 'REJECTED', code: 'STOP_REASSIGNED' })).toMatchObject({ state: 'rejected', code: 'STOP_REASSIGNED' })
    expect(settle({ ...base, result: 'DUPLICATE', original: 'REJECTED', code: 'OPEN_STOPS' })).toMatchObject({ state: 'rejected' })
  })
})
