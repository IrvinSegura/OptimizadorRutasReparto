import { Capacitor, CapacitorHttp, type HttpOptions, type HttpResponse } from '@capacitor/core'

// The same app runs in the browser (PWA) and installed on Android (Capacitor). Installed, its screens are served from
// https://localhost inside the phone, so the API needs its full address: the server of the activation link the
// driver pasted (the office's driver-app address, which passes /api on, in production or through a tunnel), so one
// APK serves any server. Its requests go through Android rather than the WebView, which Android slows down after a
// few minutes in the background, just when the office most needs the points of a driver in Waze or with the phone
// locked

/** True in the installed Android app, false in the browser. */
export const isNative = Capacitor.isNativePlatform()

// Optional when building the Android app (.env.android): the server for a driver who pastes only the code. Empty in
// the browser, where the API is on the same origin
export const DEFAULT_SERVER = (import.meta.env.VITE_API_URL ?? '').replace(/\/+$/, '')

export function apiUrl(path: string, base: string): string {
  return base && path.startsWith('/') ? base + path : path
}

/**
 * The server of a pasted activation link (https://chofer.example.com/?token=…): its origin, or null when only the
 * code was pasted. A link that is not https is refused, since Android would block it anyway.
 */
export function serverOfLink(pasted: string): string | null {
  let url: URL
  try {
    url = new URL(pasted.trim())
  } catch {
    return null
  }
  if (url.protocol !== 'https:') {
    throw new Error('El enlace debe empezar con https://. Pide en la oficina el enlace del teléfono')
  }
  return url.origin
}

/**
 * Whether a request can go through Android: everything but file uploads, which stay in the WebView (photos and
 * signatures are sent when the driver has the app open anyway).
 */
export function travelsNatively(init: RequestInit): boolean {
  return isNative && (init.body === undefined || init.body === null || typeof init.body === 'string')
}

export function nativeRequest(url: string, init: RequestInit, timeoutMs: number): HttpOptions {
  const headers: Record<string, string> = {}
  new Headers(init.headers).forEach((value, name) => {
    headers[name] = value
  })
  const body = typeof init.body === 'string' ? init.body : undefined
  const json = (headers['content-type'] ?? '').includes('json')
  return {
    url,
    method: init.method ?? 'GET',
    headers,
    // Android sends an object as JSON when the content type says so; a string it would send as it is
    data: body === undefined ? undefined : json ? (JSON.parse(body) as unknown) : body,
    connectTimeout: timeoutMs,
    readTimeout: timeoutMs,
    responseType: 'text',
  }
}

// These statuses carry no body, and the Response constructor refuses one
const NO_BODY = new Set([101, 204, 205, 304])

export function responseOf(answer: HttpResponse): Response {
  const text =
    answer.data === undefined || answer.data === null || answer.data === ''
      ? null
      : typeof answer.data === 'string'
        ? answer.data
        : JSON.stringify(answer.data)
  return new Response(NO_BODY.has(answer.status) ? null : text, { status: answer.status, headers: answer.headers })
}

export async function nativeFetch(url: string, init: RequestInit, timeoutMs: number): Promise<Response> {
  return responseOf(await CapacitorHttp.request(nativeRequest(url, init, timeoutMs)))
}
