import { driverFetch, driverJson } from '../api/client'

// Notices on the phone when the office changes the route, even locked or with the app closed (Web Push). The server
// sends them; the app only asks the driver once and hands the subscription over

export type PushState =
  /** The browser cannot (an iPhone outside the home screen, an old browser) */
  | 'unsupported'
  /** The platform has no push keys */
  | 'off'
  /** Not asked yet */
  | 'ask'
  | 'denied'
  | 'on'

function supported(): boolean {
  return 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
}

// In development the service worker is off unless DRIVER_APP_SW=1: never wait for one that will not come
async function registration(): Promise<ServiceWorkerRegistration | null> {
  const found = await navigator.serviceWorker.getRegistration()
  if (!found) {
    return null
  }
  return Promise.race([
    navigator.serviceWorker.ready,
    new Promise<null>((resolve) => setTimeout(() => resolve(null), 3_000)),
  ])
}

let serverKey: Promise<string | null> | null = null

function publicKey(): Promise<string | null> {
  serverKey ??= driverJson<{ publicKey: string | null }>('/api/v1/driver/push')
    .then((answer) => answer.publicKey)
    .catch((error: unknown) => {
      serverKey = null
      throw error
    })
  return serverKey
}

function keyBytes(base64url: string): Uint8Array<ArrayBuffer> {
  const base64 = base64url.replace(/-/g, '+').replace(/_/g, '/')
  const binary = atob(base64 + '='.repeat((4 - (base64.length % 4)) % 4))
  const bytes = new Uint8Array(new ArrayBuffer(binary.length))
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i)
  }
  return bytes
}

export async function pushState(): Promise<PushState> {
  if (!supported() || !(await registration())) {
    return 'unsupported'
  }
  if (!(await publicKey())) {
    return 'off'
  }
  if (Notification.permission === 'denied') {
    return 'denied'
  }
  return Notification.permission === 'granted' ? 'on' : 'ask'
}

/**
 * Subscribes the phone and tells the server. Safe to call on every start: an existing subscription is sent again,
 * which also moves it to this phone's driver after a new sign-in.
 *
 * @param ask whether to ask the driver for permission; on start the app only renews what was granted
 */
export async function subscribe(ask: boolean): Promise<PushState> {
  const state = await pushState()
  if (state === 'unsupported' || state === 'off' || state === 'denied' || (state === 'ask' && !ask)) {
    return state
  }
  if (state === 'ask' && (await Notification.requestPermission()) !== 'granted') {
    return Notification.permission === 'denied' ? 'denied' : 'ask'
  }
  const worker = await registration()
  const key = await publicKey()
  if (!worker || !key) {
    return 'unsupported'
  }
  let subscription = await worker.pushManager.getSubscription()
  if (!subscription) {
    subscription = await worker.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: keyBytes(key) })
  }
  const response = await driverFetch('/api/v1/driver/push', {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(subscription.toJSON()),
  })
  if (!response.ok) {
    throw new Error('No se pudieron activar los avisos')
  }
  return 'on'
}

/**
 * A notice shown by the app itself, when it is open but out of sight and the server's push is not on.
 */
export async function showLocalNotice(title: string, body: string): Promise<void> {
  if (!supported() || Notification.permission !== 'granted') {
    return
  }
  const worker = await registration()
  await worker?.showNotification(title, { body, tag: 'route', icon: '/icon.svg', badge: '/icon.svg' })
}
