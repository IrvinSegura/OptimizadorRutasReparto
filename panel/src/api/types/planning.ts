// Plans of a day: scenarios, the optimizer's solution and why it left something out.

import type { TimeWindow } from '@shared'
import type { CapacityDimension, VehicleSkill } from './common'
import type { VehicleType } from './fleet'
import type { OrderPriority } from './orders'

export type ScenarioStatus = 'DRAFT' | 'SOLVING' | 'PUBLISHED' | 'REPLACED' | 'ARCHIVED'
export type WeightProfile =
  | 'BALANCED'
  | 'FEWER_VEHICLES'
  | 'FEWER_KILOMETERS'
  | 'STRICT_PUNCTUALITY'
  | 'EVEN_WORKDAYS'
  | 'LOWER_EMISSIONS'

export interface Kpis {
  vehiclesUsed: number
  vehiclesAvailable: number
  assignedOrders: number
  unassignedOrders: number
  distanceMeters: number
  driveSeconds: number
  workSeconds: number
  waitSeconds: number
  lateStops: number
  costCents: number
  /** 0 in plans made before emissions were kept */
  co2Grams: number
}

export interface ScenarioSummary {
  id: string
  serviceDate: string
  depotId: string | null
  name: string
  status: ScenarioStatus
  weightProfile: WeightProfile
  timeLimitSeconds: number
  stops: number
  orders: number
  vehicles: number
  skippedOrders: number
  score: string | null
  feasible: boolean
  finished: boolean
  kpis: Kpis | null
  publishedAt: string | null
  publishedBy: string | null
  version: number
  createdAt: string
}

export interface ProblemDepot {
  id: string
  name: string
  latitude: number
  longitude: number
}

export interface ProblemShift {
  vehicleId: string
  vehicleName: string
  plate: string | null
  driverId: string | null
  driverName: string | null
  depotId: string
  starts: string
  ends: string
  maxWorkMinutes: number
  capacity: number[]
  skills: VehicleSkill[]
  /** Null in plans made before the type was kept */
  vehicleType?: VehicleType | null
}

/** A restricted zone a stop lies in; from and to null for the whole day */
export interface ProblemZone {
  id: string
  name: string
  blockedTypes: VehicleType[]
  from: string | null
  to: string | null
}

export interface ProblemVisit {
  id: string
  orderIds: string[]
  orderRefs: string[]
  locationId: string
  customerCode: string
  customerName: string
  address: string | null
  latitude: number
  longitude: number
  windows: TimeWindow[]
  serviceSeconds: number
  delivery: number[]
  pickup: number[]
  priority: OrderPriority
  requiredSkills: VehicleSkill[]
  amountDueCents: number
  preferredDriverId?: string | null
  preferredWindow?: TimeWindow | null
  zones?: ProblemZone[]
}

export interface SkippedOrder {
  orderId: string
  orderRef: string
  customerName: string
  reason: string
}

export interface ScenarioProblem {
  dimensions: CapacityDimension[]
  windowToleranceMinutes: number
  depots: ProblemDepot[]
  shifts: ProblemShift[]
  visits: ProblemVisit[]
  skipped: SkippedOrder[]
}

/** Times are seconds since local midnight of the service date. */
export interface PlannedStop {
  visitId: string
  arrivesAt: number
  serviceStartsAt: number
  departsAt: number
  waitSeconds: number
  lateSeconds: number
  /** A person fixed it to this vehicle: optimizing again keeps it there */
  pinned: boolean
}

export interface PlannedRoute {
  vehicleId: string
  leavesAt: number
  returnsAt: number
  distanceMeters: number
  driveSeconds: number
  workSeconds: number
  costCents: number
  peakLoad: number[]
  stops: PlannedStop[]
  /** A person fixed the whole route: optimizing again leaves it as it is */
  locked: boolean
  /** 0 in plans made before emissions were kept */
  co2Grams: number
}

/** The whole plan with a stop at one place. `position` is -1 for left out of the plan. */
export interface PlacementOutcome {
  position: number
  afterCustomer: string | null
  current: boolean
  hardScore: number
  mediumScore: number
  softScore: number
  costCents: number
  distanceMeters: number
  workSeconds: number
  lateStops: number
}

export interface VehiclePlacements {
  vehicleId: string
  vehicleName: string
  driverName: string | null
  locked: boolean
  /** Index in `positions` of the place that leaves the best plan */
  best: number
  /** Hard rules the plan would break, or break more often, with the stop at its best place */
  newlyBroken: ViolationKind[]
  positions: PlacementOutcome[]
}

/** Where a stop of a draft could go, with the plan as it is now to compare against. */
export interface StopPlacements {
  visitId: string
  customerName: string
  orderRefs: string[]
  vehicleId: string | null
  position: number
  pinned: boolean
  hardScore: number
  mediumScore: number
  softScore: number
  kpis: Kpis
  vehicles: VehiclePlacements[]
  leftOut: PlacementOutcome
}

export interface ScenarioSolution {
  hardScore: number
  mediumScore: number
  softScore: number
  finished: boolean
  routes: PlannedRoute[]
  unassignedVisitIds: string[]
  kpis: Kpis
}

export interface ScenarioDetail {
  summary: ScenarioSummary
  problem: ScenarioProblem
  solution: ScenarioSolution | null
}

export type UnassignedReason =
  | 'LOCATION_NOT_CONFIRMED'
  | 'NO_VEHICLE_WITH_SKILLS'
  | 'NO_VEHICLE_ALLOWED_IN_ZONE'
  | 'LARGER_THAN_ANY_VEHICLE'
  | 'UNREACHABLE_IN_TIME'
  | 'VEHICLES_FULL'
  | 'VEHICLES_OUT_OF_TIME'

export type ViolationKind =
  | 'OVER_CAPACITY'
  | 'LATE_ARRIVAL'
  | 'PAST_SHIFT_END'
  | 'WORKDAY_TOO_LONG'
  | 'MISSING_SKILLS'
  | 'MUST_DELIVER_LEFT_OUT'
  | 'RESTRICTED_ZONE'

export interface Explanation {
  unassigned: {
    orderId: string
    orderRef: string
    customerName: string
    visitId: string | null
    reason: UnassignedReason
    missingSkills: VehicleSkill[]
  }[]
  violations: {
    kind: ViolationKind
    vehicleId: string | null
    visitId: string | null
    amount: number
  }[]
}

export interface RouteGeometry {
  vehicleId: string
  points: { latitude: number; longitude: number }[]
}

export interface PlanProgress {
  organizationId: string
  scenarioId: string
  status: ScenarioStatus
  score: string | null
  feasible: boolean
  finished: boolean
  kpis: Kpis | null
  error: string | null
}
