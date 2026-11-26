// Changing a published day: inserting orders, re-optimizing and redistributing a stopped route.

import type { RouteStatus } from '@shared'
import type { CapacityDimension, VehicleSkill } from './common'

/** How the day's orders moved since a scenario's snapshot. */
export interface ScenarioChanges {
  /** Pending orders of the day the scenario does not have */
  newOrders: number
  /** References of the first of them */
  newOrderRefs: string[]
  /** Orders of a draft's snapshot that are no longer to plan; 0 for other states */
  removedOrders: number
  /** A driver started a route of this published plan, so it can no longer be replaced */
  routesStarted: boolean
}

/** A route with the best place on it for a last-minute order and what that costs. */
export interface InsertionOption {
  routeId: string
  vehicleName: string
  driverName: string | null
  routeStatus: RouteStatus
  /** The place it takes among the stops still ahead, from 1 */
  position: number
  /** The stop it comes right after; null when it goes first */
  afterCustomer: string | null
  arrivesAt: string
  addedSeconds: number
  addedMeters: number
  newStopLateSeconds: number
  stopsMadeLate: number
  peakLoad: number[]
  /** Null when the vehicle's capacity is unknown */
  capacity: number[] | null
  overCapacity: boolean
  overShiftSeconds: number
  overWorkdaySeconds: number
  missingSkills: VehicleSkill[]
  feasible: boolean
  recommended: boolean
}

/** How the stops still ahead on a route play out in one order */
export interface OrderSummary {
  /** Rules broken: stops late, stops in a closed zone, back after the shift, workday too long */
  problems: number
  lateStops: number
  zoneStops: number
  lateMinutes: number
  returnsAt: string
  meters: number
  overShift: boolean
  overWorkday: boolean
}

export interface StopChange {
  stopId: string
  customerName: string
  /** Where it is now among the stops ahead, from 1 */
  currentPosition: number
  proposedPosition: number
  currentArrival: string
  proposedArrival: string
  lateNow: boolean
  lateProposed: boolean
  zoneClosedProposed: boolean
}

/** A better order for the stops still ahead on a route, from where the vehicle is now */
export interface RouteProposal {
  routeId: string
  vehicleName: string
  driverName: string | null
  routeStatus: RouteStatus
  /** Stops already closed, which stay as they are */
  visited: number
  current: OrderSummary
  proposed: OrderSummary
  /** A different order that is worth applying */
  improves: boolean
  /** The stops ahead in the proposed order */
  stops: StopChange[]
}

export interface InsertionOptions {
  orderId: string
  orderRef: string
  customerName: string
  dimensions: CapacityDimension[]
  options: InsertionOption[]
}

/** Why a stop fits on no other route without breaking a rule */
export type RedistributionBlocker =
  'NO_ROUTES' | 'SKILLS' | 'LATE' | 'MAKES_OTHERS_LATE' | 'CAPACITY' | 'SHIFT' | 'WORKDAY'

export interface RedistributionReceiver {
  routeId: string
  vehicleName: string
  driverName: string | null
  routeStatus: string
  /** The stops it takes, with their place among its stops ahead (from 1) */
  received: {
    stopId: string
    customerName: string
    position: number
    arrival: string
  }[]
  returnsBefore: string
  returnsAfter: string
  addedMeters: number
  /** Every stop ahead on the route, received ones included, in the proposed order: what to apply */
  order: string[]
}

export interface RedistributionProposal {
  routeId: string
  vehicleName: string
  driverName: string | null
  routeStatus: string
  /** Stops nobody has reached yet: the ones that can move */
  pending: number
  receivers: RedistributionReceiver[]
  left: {
    stopId: string
    customerName: string
    reason: RedistributionBlocker
  }[]
}
