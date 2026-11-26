// The API's types every app reads: one definition, so the three cannot drift apart. Each mirrors a Java type of the
// backend (named in its comment); change both together.

/** shared.domain.GeoPoint */
export interface GeoPoint {
  latitude: number
  longitude: number
}

/** shared.domain.TimeWindow: local times of day, "HH:mm" */
export interface TimeWindow {
  opens: string
  closes: string
}

/** dispatch RouteStatus */
export type RouteStatus = 'ASSIGNED' | 'STARTED' | 'COMPLETED'

/** dispatch StopStatus */
export type StopStatus =
  | 'PENDING'
  | 'ARRIVED'
  | 'DELIVERED'
  | 'PARTIALLY_DELIVERED'
  | 'FAILED'
  | 'SKIPPED'
  | 'CANCELLED'

/** dispatch OrderOutcome: how one order of a stop ended */
export type OrderOutcome = 'DELIVERED' | 'PARTIALLY_DELIVERED' | 'REJECTED'

/** dispatch PaymentMethod; CREDIT means the customer pays later, on their account */
export type PaymentMethod = 'CASH' | 'TRANSFER' | 'CARD' | 'CREDIT'

/** dispatch FailureReason */
export type FailureReason =
  | 'CUSTOMER_CLOSED'
  | 'CUSTOMER_ABSENT'
  | 'ORDER_REJECTED'
  | 'NO_PAYMENT'
  | 'WRONG_ADDRESS'
  | 'NO_ACCESS'
  | 'OUT_OF_TIME'
  | 'VEHICLE_PROBLEM'
  | 'OTHER'
