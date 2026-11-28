// The driver API's payloads, as the server sends and expects them

import type { FailureReason, GeoPoint, OrderOutcome, PaymentMethod, RouteStatus, StopStatus, TimeWindow } from '@shared'

export type { FailureReason, GeoPoint, OrderOutcome, PaymentMethod, RouteStatus, StopStatus, TimeWindow }

export type IncidentKind = 'VEHICLE_BREAKDOWN' | 'ACCIDENT' | 'TRAFFIC' | 'CUSTOMER_CLOSED' | 'OTHER'

export interface OrderLine {
  orderId: string
  orderRef: string | null
  outcome: OrderOutcome | null
  reason: string | null
}

export interface ProofSummary {
  receivedBy: string | null
  photos: number
  signed: boolean
  returnedContainers: number
  amountCollectedCents: number
  paymentMethod: PaymentMethod | null
  distanceToCustomerMeters: number | null
  outsideGeofence: boolean
  recordedAt: string
  reviewedAt: string | null
}

export interface Stop {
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
  delivery: number[]
  pickup: number[]
  notes: string[]
  amountDueCents: number
  plannedArrival: string | null
  plannedDeparture: string | null
  status: StopStatus
  arrivedAt: string | null
  completedAt: string | null
  failureReason: FailureReason | null
  failureNotes: string | null
  cancelledReason: string | null
  orders: OrderLine[]
  proof: ProofSummary | null
  version: number
}

export interface DriverRoute {
  id: string
  status: RouteStatus
  vehicleName: string
  plate: string | null
  depotName: string | null
  depot: GeoPoint
  /** Where the day ends when it is not where the vehicle loads; absent on routes saved before it existed. */
  returnDepotName?: string | null
  returnDepot?: GeoPoint | null
  plannedStart: string | null
  plannedEnd: string | null
  startedAt: string | null
  completedAt: string | null
  odometerStartKm: number | null
  cashCountedCents: number | null
  version: number
  stops: Stop[]
  /** Pauses on the route, oldest first; the last one is open while endedAt is null */
  breaks: RouteBreak[]
}

export interface RouteBreak {
  startedAt: string
  endedAt: string | null
}

export interface IncidentMessage {
  id: string
  author: 'OFFICE' | 'DRIVER'
  body: string
  createdAt: string
}

/** Today's general conversation with the office, oldest message first */
export interface DriverChat {
  driverId: string
  driverName: string
  serviceDate: string
  vehicleName: string | null
  messages: IncidentMessage[]
}

/** An incident the driver reported today, with its conversation with the office */
export interface DriverIncident {
  incident: {
    id: string
    routeId: string
    stopId: string | null
    kind: string
    description: string | null
    status: 'OPEN' | 'RESOLVED'
    reportedAt: string
    resolution: string | null
  }
  customerName: string | null
  messages: IncidentMessage[]
}

/** How one past route went, for the history */
export interface RouteSummary {
  id: string
  serviceDate: string
  vehicleName: string
  plate: string | null
  status: RouteStatus
  plannedStart: string | null
  startedAt: string | null
  completedAt: string | null
  stopsTotal: number
  stopsDelivered: number
  stopsFailed: number
  stopsOpen: number
  cashCollectedCents: number
  cashCountedCents: number | null
  currency: string
  openIncidents: number
  breakSeconds: number
}

export interface DriverSettings {
  timeZone: string
  currency: string
  capacityDimensions: string[]
  capacityUnits: string[]
  requirePhoto: boolean
  requireSignature: boolean
  cashOnDelivery: boolean
  geofenceRadiusMeters: number
  /** The office's phone; null when the organization has none */
  officePhone: string | null
}

export interface DriverDay {
  serviceDate: string
  settings: DriverSettings
  route: DriverRoute | null
}

export interface DriverSession {
  accessToken: string
  expiresAt: string
  organizationId: string
  driverId: string
  driverName: string
  deviceId: string
  deviceSecret: string
}

export type ActionKind =
  | 'START_ROUTE'
  | 'ARRIVE'
  | 'DELIVER'
  | 'FAIL'
  | 'SKIP'
  | 'REPORT_INCIDENT'
  | 'CLOSE_CASH'
  | 'COMPLETE_ROUTE'
  | 'START_BREAK'
  | 'END_BREAK'
  /** The driver read the office's changes to the route: the office sees they reached them */
  | 'SEE_CHANGES'
  /** The driver checked the truck before leaving: what was not right reaches the office as an alert */
  | 'CHECK_VEHICLE'

/** What the driver checks on the truck before leaving. */
export type CheckItem = 'TIRES' | 'LIGHTS' | 'BRAKES' | 'FLUIDS' | 'FUEL' | 'DOCUMENTS' | 'CARGO_AREA'

export interface OrderResult {
  orderId: string
  outcome: OrderOutcome
  reason?: string | null
}

/**
 * One thing the driver did, as recorded on the phone. Which fields matter depends on the kind.
 */
export interface DriverAction {
  clientActionId: string
  kind: ActionKind
  deviceTime: string
  routeId: string
  stopId?: string | null
  latitude?: number | null
  longitude?: number | null
  odometerKm?: number | null
  receivedBy?: string | null
  orders?: OrderResult[]
  photoIds?: string[]
  signatureId?: string | null
  amountCollectedCents?: number | null
  paymentMethod?: PaymentMethod | null
  returnedContainers?: number | null
  reason?: FailureReason | null
  notes?: string | null
  incidentId?: string | null
  incidentKind?: IncidentKind | null
  description?: string | null
  cashCountedCents?: number | null
  /** CHECK_VEHICLE: the items that were not right; empty when everything was */
  failedChecks?: CheckItem[]
}

export interface ActionResult {
  clientActionId: string
  result: 'APPLIED' | 'DUPLICATE' | 'REJECTED' | 'RETRY'
  original: string | null
  code: string | null
  message: string | null
}

export interface ArrivalSuggestion {
  stopId: string
  customerName: string
  distanceMeters: number
}

export interface IngestResult {
  accepted: number
  suggestedArrival: ArrivalSuggestion | null
}
