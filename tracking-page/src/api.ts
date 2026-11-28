// The public tracking API: the token in the link is the only credential

import type { GeoPoint, OrderOutcome, PaymentMethod, RouteStatus, StopStatus, TimeWindow } from '@shared'

export type { GeoPoint, OrderOutcome, PaymentMethod, RouteStatus, StopStatus, TimeWindow }


export interface PublicRating {
  score: number
  comment: string | null
  createdAt: string
}

export interface PublicStopView {
  organizationName: string
  customerName: string
  address: string | null
  status: StopStatus
  routeStatus: RouteStatus
  /** ISO date the delivery is planned for */
  serviceDate: string
  timeZone: string
  stopsBefore: number
  next: boolean
  eta: string | null
  windows: TimeWindow[]
  arrivedAt: string | null
  completedAt: string | null
  destination: GeoPoint | null
  vehicle: { point: GeoPoint; heading: number | null; recordedAt: string } | null
  driverName: string | null
  orderRefs: string[]
  canRate: boolean
  rating: PublicRating | null
  receipt: PublicReceipt | null
  /** The organization's phone to call or message; null when it has none */
  contactPhone: string | null
  /** What the customer already told the office about this delivery, oldest first */
  requests: PublicRequest[]
  /** The customer may still say nobody will be there, ask for another day or give instructions */
  canRequest: boolean
  /** The delivery is done and the customer may report a problem with it */
  canReport: boolean
  /** The customer asked not to get the email notices */
  unsubscribed: boolean
  /** The same place's other deliveries whose link still works, latest first */
  otherVisits: PublicVisit[]
  /** Why it could not be delivered, as the driver recorded it; only for a failed delivery */
  failureReason: string | null
  /** The delivery failed and the customer may still propose another day */
  canReschedule: boolean
  /** The organization's color (#rrggbb); null keeps the platform's blue */
  brandColor: string | null
  /** A link to the organization's logo that expires within the hour; null without one */
  logoUrl: string | null
}

export interface PublicVisit {
  token: string
  /** ISO date */
  serviceDate: string
  status: StopStatus
  /** The planned arrival while it is to come; when it ended once done */
  time: string
  orderRefs: string[]
}

export type RequestKind = 'NOT_AVAILABLE' | 'RESCHEDULE' | 'INSTRUCTIONS' | 'PROBLEM'

export interface PublicRequest {
  kind: RequestKind
  message: string | null
  /** ISO date, only for RESCHEDULE */
  preferredDate: string | null
  createdAt: string
  /** What the office answered, once it did */
  reply: string | null
  repliedAt: string | null
}

export type Dimension = 'WEIGHT' | 'VOLUME' | 'BOXES' | 'PALLETS' | 'UNITS'
/** What was delivered and paid, once the driver closes the stop. Photo links work for a few minutes. */
export interface PublicReceipt {
  receivedBy: string | null
  recordedAt: string
  amountDueCents: number
  amountCollectedCents: number
  paymentMethod: PaymentMethod | null
  currency: string
  returnedContainers: number
  /** Base units: grams, cubic centimeters or pieces */
  quantities: { dimension: Dimension; value: number }[]
  orders: { reference: string | null; outcome: OrderOutcome | null; reason: string | null }[]
  signatureUrl: string | null
  photoUrls: string[]
}

export class TrackingError extends Error {
  constructor(
    readonly status: number,
    readonly code: string | null,
    message: string,
  ) {
    super(message)
  }
}

export interface Link {
  token: string
  /** /s/<token>/baja: the email's link to stop the notices */
  unsubscribe: boolean
}

/** The link in a notice: /s/AbC123… or /s/AbC123…/baja; null on any other path. */
export function linkFromPath(pathname: string): Link | null {
  const match = /^\/s\/([A-Za-z0-9_-]{20,100})(\/baja)?\/?$/.exec(pathname)
  return match ? { token: match[1], unsubscribe: Boolean(match[2]) } : null
}

/** The token from a link such as /s/AbC123…; null on any other path. */
export function tokenFromPath(pathname: string): string | null {
  return linkFromPath(pathname)?.token ?? null
}

function base(token: string): string {
  return `/api/v1/public/track/${encodeURIComponent(token)}`
}

async function call<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, { ...init, headers: { Accept: 'application/json', ...init?.headers } })
  if (!response.ok) {
    let code: string | null = null
    let detail = 'No se pudo completar la operación.'
    try {
      const problem = (await response.json()) as { code?: string; detail?: string }
      code = problem.code ?? null
      detail = problem.detail ?? detail
    } catch {
      // Not a Problem Details body: keep the generic message
    }
    throw new TrackingError(response.status, code, detail)
  }
  // 204: nothing to read
  return (response.status === 204 ? undefined : await response.json()) as T
}

export function fetchStop(token: string): Promise<PublicStopView> {
  return call<PublicStopView>(base(token), { cache: 'no-store' })
}

export function rate(token: string, score: number, comment: string): Promise<PublicRating> {
  return call<PublicRating>(`${base(token)}/rating`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ score, comment: comment.trim() || null }),
  })
}

export function sendRequest(
  token: string,
  kind: RequestKind,
  message: string,
  preferredDate: string | null,
): Promise<PublicRequest> {
  return call<PublicRequest>(`${base(token)}/requests`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ kind, message: message.trim() || null, preferredDate }),
  })
}

export function unsubscribe(token: string): Promise<void> {
  return call<void>(`${base(token)}/unsubscribe`, { method: 'POST' })
}

export function eventsUrl(token: string): string {
  return `${base(token)}/events`
}

// The store's own page: /t/<token>, one link per store that keeps working from one order to the next

/** OFFERED waits for the store; EXPIRED was not answered in time. */
export type OfferStatus = 'OFFERED' | 'CONFIRMED' | 'DECLINED' | 'EXPIRED'

export interface StoreOffer {
  id: string
  /** ISO date the order would arrive */
  deliveryDate: string
  /** Per capacity dimension, in base units, in the order of StoreView.dimensions */
  suggested: number[]
  /** What the store confirmed; null until it does */
  ordered: number[] | null
  status: OfferStatus
  /** Like AP-261116-004, once confirmed */
  orderRef: string | null
  /** Until when the store can answer or change its answer */
  respondBy: string
  open: boolean
}

export interface StoreDelivery {
  /** Opens the delivery's own tracking page */
  token: string
  serviceDate: string
  status: StopStatus
  time: string
  orderRefs: string[]
  /** Delivered, so a problem with it can be reported */
  canReport: boolean
}

export interface StoreView {
  organizationName: string
  brandColor: string | null
  logoUrl: string | null
  contactPhone: string | null
  customerName: string
  label: string | null
  address: string | null
  timeZone: string
  dimensions: Dimension[]
  /** The latest suggested order whose day has not passed */
  offer: StoreOffer | null
  /** Upcoming and recent deliveries, latest first */
  deliveries: StoreDelivery[]
}

export type Page = { kind: 'track'; link: Link } | { kind: 'store'; token: string } | null

/** /s/<token> follows one delivery; /t/<token> is the store's own page. */
export function pageFromPath(pathname: string): Page {
  const link = linkFromPath(pathname)
  if (link) {
    return { kind: 'track', link }
  }
  const store = /^\/t\/([A-Za-z0-9_-]{20,100})\/?$/.exec(pathname)
  return store ? { kind: 'store', token: store[1] } : null
}

function storeBase(token: string): string {
  return `/api/v1/public/store/${encodeURIComponent(token)}`
}

export function fetchStore(token: string): Promise<StoreView> {
  return call<StoreView>(storeBase(token), { cache: 'no-store' })
}

export function confirmOffer(token: string, offerId: string, quantities: number[]): Promise<StoreOffer> {
  return call<StoreOffer>(`${storeBase(token)}/auto-orders/${encodeURIComponent(offerId)}/confirm`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ quantities }),
  })
}

export function declineOffer(token: string, offerId: string): Promise<StoreOffer> {
  return call<StoreOffer>(`${storeBase(token)}/auto-orders/${encodeURIComponent(offerId)}/decline`, {
    method: 'POST',
  })
}
