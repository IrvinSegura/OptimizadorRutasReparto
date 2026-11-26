// The day on the street: routes, stops, proofs, incidents and the chat with drivers.

import type { GeoPoint, RouteStatus, StopStatus, TimeWindow } from '@shared'

export interface DriverChatMessage {
  id: string
  author: 'OFFICE' | 'DRIVER'
  body: string
  createdAt: string
}

/** A driver's general conversation with the office on one day. */
export interface DriverChat {
  driverId: string
  driverName: string
  serviceDate: string
  vehicleName: string | null
  messages: DriverChatMessage[]
}

export interface DriverChatInboxItem {
  driverId: string
  driverName: string
  serviceDate: string
  vehicleName: string | null
  messages: number
  lastBody: string
  lastAuthor: 'OFFICE' | 'DRIVER'
  lastAt: string
  /** The driver wrote last: the office owes an answer */
  pending: boolean
}

export type IncidentStatus = 'OPEN' | 'RESOLVED'

export interface RouteSummary {
  id: string
  scenarioId: string
  serviceDate: string
  vehicleId: string
  vehicleName: string
  plate: string | null
  driverId: string | null
  driverName: string | null
  depotName: string | null
  status: RouteStatus
  plannedStart: string | null
  plannedEnd: string | null
  plannedDistanceMeters: number
  startedAt: string | null
  completedAt: string | null
  stopsTotal: number
  stopsDelivered: number
  stopsFailed: number
  stopsOpen: number
  nextStopId: string | null
  nextStopName: string | null
  cashCollectedCents: number
  cashCountedCents: number | null
  currency: string
  openIncidents: number
  outsideGeofence: number
  /** When the driver's current break started; null while driving */
  onBreakSince: string | null
  /** Breaks taken so far, the current one up to now included */
  breakSeconds: number
  /** When the office last changed the route on the road; null if it never did */
  changedAt: string | null
  /** When the driver last confirmed reading the changes; behind changedAt while the last one is unread */
  changesSeenAt: string | null
  version: number
}

export interface OrderLine {
  orderId: string
  orderRef: string | null
  outcome: 'DELIVERED' | 'PARTIALLY_DELIVERED' | 'REJECTED' | null
  reason: string | null
}

export interface ProofSummary {
  receivedBy: string | null
  photos: number
  signed: boolean
  returnedContainers: number
  amountCollectedCents: number
  paymentMethod: string | null
  distanceToCustomerMeters: number | null
  outsideGeofence: boolean
  recordedAt: string
  reviewedAt: string | null
}

export interface StopView {
  id: string
  routeId: string
  sequence: number
  customerName: string
  customerCode: string | null
  address: string | null
  phone: string | null
  accessNotes: string | null
  point: GeoPoint
  windows: TimeWindow[]
  serviceSeconds: number
  /** Aligned with the organization's capacity dimensions, in base units */
  delivery: number[]
  pickup: number[]
  notes: string[]
  amountDueCents: number
  plannedArrival: string | null
  plannedDeparture: string | null
  status: StopStatus
  arrivedAt: string | null
  completedAt: string | null
  failureReason: string | null
  failureNotes: string | null
  cancelledReason: string | null
  orders: OrderLine[]
  proof: ProofSummary | null
  version: number
}

export interface IncidentView {
  id: string
  routeId: string
  stopId: string | null
  kind: string
  description: string | null
  photos: number
  point: GeoPoint | null
  status: IncidentStatus
  reportedAt: string
  resolvedAt: string | null
  resolution: string | null
  /** How many messages its conversation with the driver has */
  messages: number
  /** The driver wrote last: the office owes an answer */
  awaitingOffice: boolean
}

export interface IncidentMessageView {
  id: string
  author: 'OFFICE' | 'DRIVER'
  body: string
  createdAt: string
}

/** An incident with its conversation between the office and the driver, oldest first. */
export interface IncidentThread {
  incident: IncidentView
  messages: IncidentMessageView[]
}

/** One conversation with a driver in the office's inbox. */
export interface IncidentInboxItem {
  incident: IncidentView
  serviceDate: string
  vehicleName: string
  driverName: string | null
  /** The store it happened at; null when the incident is not about a stop */
  customerName: string | null
  lastBody: string | null
  /** Null while nobody wrote */
  lastAuthor: 'OFFICE' | 'DRIVER' | null
  /** The latest message, or the report itself */
  lastAt: string
  /** The driver wrote last, or an open incident nobody wrote about yet */
  pending: boolean
}

export interface RouteDetail {
  summary: RouteSummary
  depot: GeoPoint
  /** Where it ends the day when that is not where it loads */
  returnDepot: GeoPoint | null
  stops: StopView[]
  incidents: IncidentView[]
}

export interface ProofView {
  stopId: string
  summary: ProofSummary
  point: GeoPoint | null
  signatureUrl: string | null
  photoUrls: string[]
}

export interface VehiclePosition {
  routeId: string
  serviceDate: string
  vehicleId: string
  vehicleName: string
  driverName: string | null
  routeStatus: RouteStatus
  recordedAt: string | null
  latitude: number | null
  longitude: number | null
  accuracyMeters: number | null
  speedMps: number | null
  heading: number | null
  batteryPercent: number | null
}

export interface StopEtaView {
  stopId: string
  sequence: number
  customerName: string
  status: StopStatus
  plannedArrival: string | null
  eta: string | null
  late: boolean
  source: 'PLAN' | 'GPS'
}

export interface RouteTracking {
  routeId: string
  position: VehiclePosition
  stops: StopEtaView[]
  plannedLine: GeoPoint[]
  actualLine: GeoPoint[]
}
