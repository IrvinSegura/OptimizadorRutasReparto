import { db, device, token } from '../offline/db'
import { hashPin } from '../device/pin'
import { DEFAULT_SERVER, apiUrl, isNative, nativeFetch, travelsNatively } from '../device/native'
import type { DriverSession } from './types'

/**
 * The API's error body (RFC 9457 problem details with our code).
 */
export class ApiError extends Error {
  readonly status: number
  readonly code: string

  constructor(status: number, body: Record<string, unknown> | null) {
    super(typeof body?.detail === 'string' ? body.detail : `HTTP ${status}`)
    this.status = status
    this.code = typeof body?.code === 'string' ? body.code : `HTTP_${status}`
  }
}

/**
 * The server cannot be reached: no signal, or it did not answer in time. Whatever was being sent stays queued.
 */
export class OfflineError extends Error {}

/**
 * The phone was revoked from the office, or its secret no longer matches: only a new activation link helps.
 */
export class DeviceRevokedError extends Error {}

/**
 * Signing in again on the way to another call failed (a PIN changed from the office, too many wrong PINs, the server
 * busy). It says nothing about what was being sent, which stays queued.
 */
export class SignInError extends Error {}

// A sign-in made only to renew the token: its refusals must never count as a refusal of the call behind it
async function signInAgain(pin: string): Promise<string> {
  try {
    return (await login(pin)).accessToken
  } catch (error) {
    if (error instanceof ApiError) {
      throw new SignInError(
        error.code === 'DEVICE_LOCKED'
          ? 'Demasiados PIN incorrectos: espera unos minutos'
          : error.code === 'INVALID_PIN'
            ? 'El PIN ya no es el mismo: bloquea la app y entra con el nuevo'
            : `No se pudo volver a entrar (${error.status})`,
      )
    }
    throw error
  }
}

const TIMEOUT_MS = 20_000
// A token this close to expiring is renewed before it is used
const RENEW_MARGIN_MS = 2 * 60_000

// The PIN typed to unlock the app, kept in memory only, to sign in again when the token expires
let unlockedPin: string | null = null

export function rememberPin(pin: string | null): void {
  unlockedPin = pin
}

export function isUnlocked(): boolean {
  return unlockedPin !== null
}

// Where the installed app finds the API: the server it was activated with, kept with the device. The browser uses
// its own origin
let server: string | undefined

async function serverAddress(): Promise<string> {
  if (!isNative) {
    return DEFAULT_SERVER
  }
  const known = server ?? (await device())?.server ?? DEFAULT_SERVER
  server = known
  return known
}

async function send(path: string, init: RequestInit): Promise<Response> {
  const url = apiUrl(path, await serverAddress())
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), TIMEOUT_MS)
  try {
    if (travelsNatively(init)) {
      return await nativeFetch(url, init, TIMEOUT_MS)
    }
    return await fetch(url, { ...init, signal: controller.signal })
  } catch {
    throw new OfflineError('Sin conexión con el servidor')
  } finally {
    clearTimeout(timer)
  }
}

async function failure(response: Response): Promise<ApiError> {
  let body: Record<string, unknown> | null = null
  try {
    body = (await response.json()) as Record<string, unknown>
  } catch {
    // A proxy error page or an empty body
  }
  return new ApiError(response.status, body)
}

async function postJson<T>(path: string, json: unknown, headers: Record<string, string> = {}): Promise<T> {
  const response = await send(path, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Accept: 'application/json', ...headers },
    body: JSON.stringify(json),
  })
  if (!response.ok) {
    throw await failure(response)
  }
  return (await response.json()) as T
}

async function saveSession(session: DriverSession): Promise<void> {
  await db.meta.put({ key: 'token', accessToken: session.accessToken, expiresAt: session.expiresAt })
}

/**
 * Links this phone to the driver with the token from the office's link, under a PIN the driver chooses.
 *
 * @param linkServer the installed app's server, from the pasted link; null keeps the one it has or the build's
 */
export async function activate(
  activationToken: string,
  pin: string,
  deviceName: string,
  linkServer: string | null = null,
): Promise<DriverSession> {
  if (isNative) {
    server = linkServer ?? (await device())?.server ?? DEFAULT_SERVER
    if (!server) {
      throw new Error('Pega el enlace completo que te dieron en la oficina, no solo el código')
    }
  }
  const session = await postJson<DriverSession>('/api/v1/auth/driver/activation', {
    token: activationToken,
    pin,
    deviceName,
  })
  const { hash, salt } = await hashPin(pin)
  await db.transaction('rw', db.meta, async () => {
    await db.meta.put({
      key: 'device',
      organizationId: session.organizationId,
      driverId: session.driverId,
      driverName: session.driverName,
      deviceId: session.deviceId,
      deviceSecret: session.deviceSecret,
      pinHash: hash,
      pinSalt: salt,
      failedPins: 0,
      ...(isNative ? { server } : {}),
    })
    await saveSession(session)
  })
  rememberPin(pin)
  return session
}

/**
 * Signs in again with the phone's secret and the PIN. A wrong PIN or a revoked phone answer 401.
 */
export async function login(pin: string): Promise<DriverSession> {
  const linked = await device()
  if (!linked) {
    throw new DeviceRevokedError('Este teléfono no está activado')
  }
  try {
    const session = await postJson<DriverSession>('/api/v1/auth/driver/login', {
      organizationId: linked.organizationId,
      deviceId: linked.deviceId,
      deviceSecret: linked.deviceSecret,
      pin,
    })
    await saveSession(session)
    return session
  } catch (error) {
    if (error instanceof ApiError && error.status === 401 && error.code === 'INVALID_DEVICE_CREDENTIALS') {
      // The secret is right only for an active device: this one was revoked
      throw new DeviceRevokedError('Este teléfono fue desactivado desde la oficina')
    }
    throw error
  }
}

async function accessToken(): Promise<string> {
  const current = await token()
  if (current && new Date(current.expiresAt).getTime() - Date.now() > RENEW_MARGIN_MS) {
    return current.accessToken
  }
  if (!unlockedPin) {
    throw new OfflineError('Desbloquea la app para sincronizar')
  }
  return signInAgain(unlockedPin)
}

/**
 * Calls the driver API with the token, signing in again once if the server no longer accepts it.
 */
export async function driverFetch(path: string, init: RequestInit = {}): Promise<Response> {
  const attempt = async (bearer: string) => {
    const headers = new Headers(init.headers)
    headers.set('Authorization', `Bearer ${bearer}`)
    return send(path, { ...init, headers })
  }
  let response = await attempt(await accessToken())
  if (response.status === 401 && unlockedPin) {
    response = await attempt(await signInAgain(unlockedPin))
    if (response.status === 401) {
      throw new DeviceRevokedError('Este teléfono fue desactivado desde la oficina')
    }
  }
  return response
}

export async function driverJson<T>(path: string, json?: unknown): Promise<T> {
  const response = await driverFetch(path, json === undefined
    ? { headers: { Accept: 'application/json' } }
    : {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify(json),
      })
  if (!response.ok) {
    throw await failure(response)
  }
  return (await response.json()) as T
}

export async function uploadFile(id: string, blob: Blob, contentType: string): Promise<void> {
  const response = await driverFetch(`/api/v1/driver/files/${id}`, {
    method: 'PUT',
    headers: { 'Content-Type': contentType },
    body: blob,
  })
  if (!response.ok) {
    throw await failure(response)
  }
}
