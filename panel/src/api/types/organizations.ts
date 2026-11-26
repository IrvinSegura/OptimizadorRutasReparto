// The organization and how it looks to its customers.

import type { CapacityDimension } from './common'

/** How the organization looks to its customers; the logo link expires within the hour */
export interface Brand {
  color: string | null
  logoUrl: string | null
}

export interface OrganizationView {
  id: string
  name: string
  createdAt: string
  timeZone: string
  currency: string
  locale: string
  capacityDimensions: CapacityDimension[]
  costPerKmCents: number
  costPerHourCents: number
  vehicleFixedCostCents: number
  /** How far from the customer a delivery may be recorded before it raises an alert */
  geofenceRadiusMeters: number
  windowToleranceMinutes: number
  requirePhoto: boolean
  requireSignature: boolean
  cashOnDelivery: boolean
  /** Days the trucks' positions are kept */
  locationRetentionDays: number
  updatedAt: string
}
