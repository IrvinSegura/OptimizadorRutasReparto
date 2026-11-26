// Presales: visit plans, territories, sales routes and auto-orders.

import type { GeoPoint } from '@shared'
import type { CapacityDimension, DayOfWeek } from './common'

export type VisitFrequency = 'WEEKLY' | 'FORTNIGHTLY' | 'FOUR_WEEKLY'

/** How often a store's location is visited by a sales rep, and by whom once a territory placed it. */
export interface VisitPlanView {
  locationId: string
  customerId: string
  customerCode: string | null
  customerName: string | null
  label: string | null
  address: string | null
  /** Whether the location is on the map; one that is not is left out of the territory */
  mapped: boolean
  frequency: VisitFrequency
  visitsPerWeek: number
  allowedDays: DayOfWeek[]
  visitMinutes: number
  repId: string | null
  repName: string | null
  /** Days of the four-week cycle, 0 to 27: week × 7 + weekday, Monday 0 */
  slots: number[]
}

export interface VisitPlanRequest {
  frequency: VisitFrequency
  visitsPerWeek: number
  allowedDays: DayOfWeek[]
  visitMinutes: number
}

export interface TerritoryPlan {
  id: string
  status: 'SOLVING' | 'SOLVED' | 'APPLIED' | 'FAILED'
  maxVisitsPerDay: number
  timeLimitSeconds: number
  /** Broken rules; 0 when feasible */
  hardScore: number | null
  softScore: number | null
  error: string | null
  createdBy: string
  createdAt: string
  solvedAt: string | null
  appliedAt: string | null
}

/** How a rep's four-week cycle comes out; minutes of visits only, without driving. */
export interface RepLoad {
  repId: string
  repName: string | null
  stores: number
  averageMinutes: number
  busiestMinutes: number
  quietestMinutes: number
  workingDays: number
}

export interface TerritoryAssignment {
  locationId: string
  customerName: string | null
  label: string | null
  repId: string
  repName: string | null
  frequency: VisitFrequency
  slots: number[]
  currentRepId: string | null
  repChanged: boolean
  daysChanged: boolean
}

export interface TerritoryView {
  plan: TerritoryPlan
  stores: number
  /** Stores that change rep or days against what they have now */
  moved: number
  reps: RepLoad[]
  assignments: TerritoryAssignment[]
}

export type SalesVisitStatus = 'PENDING' | 'ORDERED' | 'NO_ORDER'

export interface SalesVisitView {
  id: string
  /** Null for a visit that did not fit the rep's day */
  sequence: number | null
  arrivesAt: string | null
  departsAt: string | null
  status: SalesVisitStatus
  noOrderReason: string | null
  orderId: string | null
  deliveryDate: string | null
  locationId: string
  customerId: string
  customerCode: string | null
  customerName: string | null
  label: string | null
  address: string | null
  point: GeoPoint | null
  phone: string | null
  expected: number[] | null
  confidence: string | null
}

export interface SalesRouteView {
  id: string
  repId: string
  repName: string | null
  leavesAt: string | null
  returnsAt: string | null
  distanceMeters: number
  visits: SalesVisitView[]
}

// Auto-orders: the day before, each store the forecast expects gets its usual order to confirm, change or skip

export type ForecastConfidence = 'HIGH' | 'MEDIUM' | 'LOW'
/** OFFERED waits for the store; EXPIRED was not answered in time */
export type AutoOrderStatus = 'OFFERED' | 'CONFIRMED' | 'DECLINED' | 'EXPIRED'

export interface AutoOrderSettings {
  enabled: boolean
  /** "16:00" or "16:00:00", the day before the delivery, in the organization's time zone */
  sendAt: string
  /** Until when stores answer, that same day */
  respondBy: string
  minConfidence: ForecastConfidence
}

export interface AutoOrderOffer {
  id: string
  locationId: string
  customerId: string
  customerCode: string | null
  customerName: string | null
  label: string | null
  /** Per capacity dimension, in base units */
  suggested: number[]
  ordered: number[] | null
  confidence: ForecastConfidence
  status: AutoOrderStatus
  orderId: string | null
  orderRef: string | null
  respondBy: string
  createdAt: string
  answeredAt: string | null
}

export interface AutoOrderDay {
  deliveryDate: string
  timeZone: string
  settings: AutoOrderSettings
  dimensions: CapacityDimension[]
  units: string[]
  offers: AutoOrderOffer[]
  confirmed: number
  declined: number
  waiting: number
  expired: number
}

export interface SalesDayView {
  date: string
  /** When the orders taken that day are delivered */
  deliveryDate: string
  visits: number
  ordered: number
  noOrder: number
  unscheduled: number
  routes: SalesRouteView[]
}
