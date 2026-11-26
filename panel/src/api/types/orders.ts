// Orders, from captured to delivered.

import type { VehicleSkill } from './common'
import type { RouteDetail } from './dispatch'

export type OrderKind = 'DELIVERY' | 'PICKUP' | 'DELIVERY_AND_RETURN'
export type OrderPriority = 'NORMAL' | 'HIGH' | 'MUST_DELIVER'
export type OrderStatus =
  'PENDING' | 'PLANNED' | 'IN_TRANSIT' | 'DELIVERED' | 'PARTIALLY_DELIVERED' | 'FAILED' | 'CANCELLED'

export interface OrderView {
  id: string
  externalRef: string
  customerId: string
  customerCode: string
  customerName: string
  locationId: string
  locationLabel: string | null
  address: string | null
  latitude: number | null
  longitude: number | null
  serviceDate: string
  kind: OrderKind
  priority: OrderPriority
  demand: number[]
  pickup: number[]
  windowOpens: string | null
  windowCloses: string | null
  requiredSkills: VehicleSkill[]
  amountDueCents: number | null
  currency: string
  notes: string | null
  status: OrderStatus
  version: number
}

/** The stop that carries an order, inside its whole route. */
export interface OrderStop {
  stopId: string
  route: RouteDetail
}
