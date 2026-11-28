import { registerPlugin } from '@capacitor/core'
import type { BackgroundGeolocationPlugin } from '@capacitor-community/background-geolocation'
import { db } from '../offline/db'
import { distanceMeters } from '../offline/local'
import { isNative } from './native'

// The phone's GPS while the route is driven. Points are saved on the phone and sent in batches with everything else;
// one every few seconds, or sooner after moving, is plenty to follow the truck and spot it standing at a customer.

const MIN_INTERVAL_MS = 10_000
const MIN_DISTANCE_M = 30

export interface Position {
  latitude: number
  longitude: number
  accuracy: number | null
  at: number
}

let last: Position | null = null
const listeners = new Set<(position: Position) => void>()

export function lastPosition(): Position | null {
  return last
}

export function onPosition(listener: (position: Position) => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

interface BatteryManager {
  level: number
}

async function batteryPercent(): Promise<number | null> {
  try {
    const getBattery = (navigator as Navigator & { getBattery?: () => Promise<BatteryManager> }).getBattery
    return getBattery ? Math.round((await getBattery.call(navigator)).level * 100) : null
  } catch {
    return null
  }
}

let lastStored: Position | null = null

/** One reading of the GPS, from the browser or from Android. */
interface Reading extends Position {
  speed: number | null
  heading: number | null
}

function fromBrowser(position: GeolocationPosition): Reading {
  return {
    latitude: position.coords.latitude,
    longitude: position.coords.longitude,
    accuracy: position.coords.accuracy ?? null,
    at: position.timestamp,
    speed: position.coords.speed,
    heading: position.coords.heading,
  }
}

async function store(routeId: string, reading: Reading): Promise<void> {
  const current: Position = {
    latitude: reading.latitude,
    longitude: reading.longitude,
    accuracy: reading.accuracy,
    at: reading.at,
  }
  last = current
  listeners.forEach((listener) => listener(current))
  const moved = lastStored ? distanceMeters(lastStored, current) : Infinity
  if (lastStored && current.at - lastStored.at < MIN_INTERVAL_MS && moved < MIN_DISTANCE_M) {
    return
  }
  lastStored = current
  await db.pings.add({
    routeId,
    recordedAt: new Date(reading.at).toISOString(),
    latitude: current.latitude,
    longitude: current.longitude,
    accuracy: current.accuracy,
    speed: reading.speed,
    heading: reading.heading !== null && Number.isFinite(reading.heading) ? reading.heading : null,
    battery: await batteryPercent(),
  })
}

/**
 * Why the office may stop seeing the truck. A web app only gets the GPS while it is in front with the screen on:
 * locking the phone or switching apps stops it, and the browser says nothing. The installed Android app keeps it
 * going, so there it is always healthy.
 *
 * @param awake the screen is kept on; false when the phone refuses (battery saver, an old browser)
 * @param gapMinutes how long the app was out of sight while the route ran, the last time it came back
 */
export interface TrackingHealth {
  awake: boolean
  gapMinutes: number | null
}

// Shorter than this is a glance at another app: the points around it cover the gap
const NOTICEABLE_GAP_MS = 2 * 60_000

let health: TrackingHealth = { awake: true, gapMinutes: null }
const healthListeners = new Set<() => void>()

function setHealth(changes: Partial<TrackingHealth>): void {
  health = { ...health, ...changes }
  healthListeners.forEach((listener) => listener())
}

export function trackingHealth(): TrackingHealth {
  return health
}

export function onTrackingHealth(listener: () => void): () => void {
  healthListeners.add(listener)
  return () => healthListeners.delete(listener)
}

export function dismissGap(): void {
  setHealth({ gapMinutes: null })
}

// Android's GPS, which keeps going with the phone locked or in another app while a notification says so
const BackgroundGeolocation = registerPlugin<BackgroundGeolocationPlugin>('BackgroundGeolocation')

function startNativeTracking(routeId: string, onError: (message: string) => void): () => void {
  let watcher: string | null = null
  let stopped = false
  void BackgroundGeolocation.addWatcher(
    {
      backgroundTitle: 'Siguiendo tu ruta',
      backgroundMessage: 'La oficina ve dónde va el camión aunque uses otra app o bloquees el teléfono.',
      requestPermissions: true,
      stale: false,
    },
    (location, error) => {
      if (error) {
        onError(error.code === 'NOT_AUTHORIZED' ? 'Permite la ubicación para seguir la ruta' : 'Sin señal de GPS')
        return
      }
      if (location) {
        void store(routeId, {
          latitude: location.latitude,
          longitude: location.longitude,
          accuracy: location.accuracy,
          at: location.time ?? Date.now(),
          speed: location.speed,
          heading: location.bearing,
        })
      }
    },
  )
    .then((id) => {
      // Stopped before Android answered: let go of it right away
      if (stopped) {
        void BackgroundGeolocation.removeWatcher({ id })
      } else {
        watcher = id
      }
    })
    .catch(() => onError('No se pudo encender el GPS'))
  setHealth({ awake: true, gapMinutes: null })
  return () => {
    stopped = true
    if (watcher) {
      void BackgroundGeolocation.removeWatcher({ id: watcher })
    }
  }
}

/**
 * Follows the GPS while the route is driven; the returned function stops it. In the browser it also keeps the screen
 * on, since the GPS stops with it; the installed app goes on in the background.
 */
export function startTracking(routeId: string, onError: (message: string) => void): () => void {
  if (isNative) {
    return startNativeTracking(routeId, onError)
  }
  if (!('geolocation' in navigator)) {
    onError('Este teléfono no tiene GPS disponible')
    return () => {}
  }
  const watch = navigator.geolocation.watchPosition(
    (position) => void store(routeId, fromBrowser(position)),
    (error) => onError(error.code === error.PERMISSION_DENIED ? 'Permite la ubicación para seguir la ruta' : 'Sin señal de GPS'),
    { enableHighAccuracy: true, maximumAge: 5_000, timeout: 60_000 },
  )
  // Browsers stop the GPS of a page whose screen turns off; a wake lock keeps it on while the app is in front
  let lock: WakeLockSentinel | null = null
  let stopped = false
  let hiddenAt: number | null = document.visibilityState === 'hidden' ? Date.now() : null
  const keepAwake = async () => {
    // Still held (a visibility change raced the first request), or tracking already stopped
    if (stopped || document.visibilityState !== 'visible' || (lock && !lock.released)) {
      return
    }
    if (!('wakeLock' in navigator)) {
      setHealth({ awake: false })
      return
    }
    try {
      const granted = await navigator.wakeLock.request('screen')
      // Tracking stopped while the browser was granting it: nobody else would ever release it
      if (stopped) {
        void granted.release()
        return
      }
      lock = granted
      setHealth({ awake: true })
      // The browser lets go of it on its own, e.g. on low battery
      granted.addEventListener('release', () => {
        if (!stopped && document.visibilityState === 'visible') {
          setHealth({ awake: false })
        }
      })
    } catch {
      // Battery saver or no permission: the app still works, it just may lose the GPS with the screen off
      setHealth({ awake: false })
    }
  }
  const onVisibility = () => {
    if (document.visibilityState === 'hidden') {
      hiddenAt = Date.now()
      return
    }
    if (hiddenAt !== null && Date.now() - hiddenAt >= NOTICEABLE_GAP_MS) {
      setHealth({ gapMinutes: Math.round((Date.now() - hiddenAt) / 60_000) })
    }
    hiddenAt = null
    void keepAwake()
  }
  void keepAwake()
  document.addEventListener('visibilitychange', onVisibility)
  return () => {
    stopped = true
    navigator.geolocation.clearWatch(watch)
    document.removeEventListener('visibilitychange', onVisibility)
    void lock?.release()
    setHealth({ awake: true, gapMinutes: null })
  }
}

/**
 * One position now, for an action that records where it happened; null if the GPS takes too long.
 */
export function currentPoint(): Promise<{ latitude: number; longitude: number } | null> {
  if (last && Date.now() - last.at < 60_000) {
    return Promise.resolve({ latitude: last.latitude, longitude: last.longitude })
  }
  return new Promise((resolve) => {
    if (!('geolocation' in navigator)) {
      resolve(null)
      return
    }
    navigator.geolocation.getCurrentPosition(
      (position) => resolve({ latitude: position.coords.latitude, longitude: position.coords.longitude }),
      () => resolve(null),
      { enableHighAccuracy: true, maximumAge: 30_000, timeout: 8_000 },
    )
  })
}
