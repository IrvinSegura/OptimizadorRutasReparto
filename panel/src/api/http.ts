import type { SessionResponse } from './types'

/**
 * The API's error body (RFC 9457 problem details plus our own fields).
 */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly violations: { field: string; message: string }[]
  readonly correlationId: string | null

  constructor(status: number, body: Record<string, unknown> | null) {
    const detail = typeof body?.detail === 'string' ? body.detail : `HTTP ${status}`
    super(detail)
    this.status = status
    this.code = typeof body?.code === 'string' ? body.code : `HTTP_${status}`
    this.violations = Array.isArray(body?.violations)
      ? (body.violations as { field: string; message: string }[])
      : []
    this.correlationId = typeof body?.correlationId === 'string' ? body.correlationId : null
  }
}

// The access token lives only in memory; the refresh token is an HttpOnly cookie the browser sends to /api/v1/auth
let session: SessionResponse | null = null
let refreshing: Promise<SessionResponse | null> | null = null
const listeners = new Set<(session: SessionResponse | null) => void>()

export function currentSession(): SessionResponse | null {
  return session
}

export function setSession(next: SessionResponse | null): void {
  session = next
  listeners.forEach((listener) => listener(next))
}

export function onSessionChange(listener: (session: SessionResponse | null) => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

// Endpoints that read the refresh cookie ask for this header, which a cross-site form cannot send
export const CSRF_HEADERS = { 'X-CSRF-Protection': '1' }

/**
 * Trades the refresh cookie for a new access token. Concurrent callers share one request, since the server rotates
 * the cookie and a second use of the old one would end the session.
 *
 * Only the server saying the session ended (401, 403) signs the operator out. A 502 during a deploy, a 429 or a lost
 * connection rejects instead and keeps the session, so the next call tries again.
 */
export function refreshSession(): Promise<SessionResponse | null> {
  refreshing ??= fetch('/api/v1/auth/refresh', { method: 'POST', headers: CSRF_HEADERS, credentials: 'same-origin' })
    .then(async (response) => {
      if (response.ok) {
        const next = (await response.json()) as SessionResponse
        setSession(next)
        return next
      }
      if (response.status === 401 || response.status === 403) {
        setSession(null)
        return null
      }
      throw await failure(response)
    })
    .finally(() => {
      refreshing = null
    })
  return refreshing
}

export interface RequestOptions {
  method?: string
  query?: Record<string, string | number | boolean | null | undefined>
  json?: unknown
  form?: FormData
  /** A file sent as the whole body, with its own type (e.g. an image) */
  file?: Blob
  headers?: Record<string, string>
  signal?: AbortSignal
}

export function urlOf(path: string, query?: RequestOptions['query']): string {
  const params = new URLSearchParams()
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value !== undefined && value !== null && value !== '') {
      params.set(key, String(value))
    }
  }
  const search = params.toString()
  return search ? `${path}?${search}` : path
}

/**
 * Calls the API with the access token, renewing it once when it expired.
 */
export async function authorizedFetch(url: string, init: RequestInit = {}): Promise<Response> {
  const send = () => {
    const headers = new Headers(init.headers)
    if (session) {
      headers.set('Authorization', `Bearer ${session.accessToken}`)
    }
    return fetch(url, { ...init, headers, credentials: 'same-origin' })
  }
  let response = await send()
  if (response.status === 401 && session) {
    if (await refreshSession()) {
      response = await send()
    }
  }
  return response
}

async function failure(response: Response): Promise<ApiError> {
  let body: Record<string, unknown> | null = null
  try {
    body = (await response.json()) as Record<string, unknown>
  } catch {
    // Not JSON: a proxy error page or an empty body
  }
  return new ApiError(response.status, body)
}

export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json', ...options.headers }
  let body: BodyInit | undefined
  if (options.json !== undefined) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(options.json)
  } else if (options.form) {
    body = options.form
  } else if (options.file) {
    headers['Content-Type'] = options.file.type || 'application/octet-stream'
    body = options.file
  }
  const response = await authorizedFetch(urlOf(path, options.query), {
    method: options.method ?? (body ? 'POST' : 'GET'),
    headers,
    body,
    signal: options.signal,
  })
  if (!response.ok) {
    throw await failure(response)
  }
  if (response.status === 204 || response.headers.get('Content-Length') === '0') {
    return undefined as T
  }
  const text = await response.text()
  return (text ? JSON.parse(text) : undefined) as T
}

/**
 * Downloads a file the API serves as an attachment, keeping the name it suggests.
 */
export async function download(path: string, fallbackName: string, accept = 'application/pdf'): Promise<void> {
  const response = await authorizedFetch(path, { headers: { Accept: accept } })
  if (!response.ok) {
    throw await failure(response)
  }
  const blob = await response.blob()
  const link = document.createElement('a')
  link.href = URL.createObjectURL(blob)
  link.download = fileNameOf(response.headers.get('Content-Disposition')) ?? fallbackName
  document.body.append(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(link.href), 10_000)
}

export function fileNameOf(disposition: string | null): string | null {
  if (!disposition) {
    return null
  }
  const encoded = /filename\*=UTF-8''([^;]+)/i.exec(disposition)
  if (encoded) {
    try {
      return decodeURIComponent(encoded[1].trim())
    } catch {
      // Fall through to the plain name
    }
  }
  const plain = /filename="?([^";]+)"?/i.exec(disposition)
  return plain ? plain[1].trim() : null
}
