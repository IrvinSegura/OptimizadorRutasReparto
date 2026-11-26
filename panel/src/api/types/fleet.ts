// Depots, vehicles, drivers, their availability and the zones.

import type { EtaAccuracy } from './analytics'
import type { DayOfWeek, VehicleSkill } from './common'

export type VehicleType = 'MOTORCYCLE' | 'VAN' | 'TRUCK_3_5T' | 'TRUCK_10T'
/** Liters per 100 km, or kWh for ELECTRIC */
export type FuelType = 'DIESEL' | 'GASOLINE' | 'LPG' | 'ELECTRIC'

/** An area some vehicle types may not enter; restrictedFrom and restrictedTo null for the whole day */
export interface ZoneView {
  id: string
  name: string
  area: { latitude: number; longitude: number }[]
  blockedTypes: VehicleType[]
  restrictedFrom: string | null
  restrictedTo: string | null
}

export interface DeliveryZoneView {
  id: string
  name: string
  /** #rrggbb */
  color: string
  area: { latitude: number; longitude: number }[]
}

/** Results of the period in one delivery zone; zoneId null gathers the stops outside every zone. */
export interface AnalyticsZone {
  zoneId: string | null
  name: string | null
  color: string | null
  routes: number
  stops: number
  visited: number
  delivered: number
  failed: number
  onTimeRate: number | null
  otifRate: number | null
  failureRate: number | null
  averageDelayMinutes: number | null
  eta: EtaAccuracy
}

export interface DepotView {
  id: string
  name: string
  address: string | null
  latitude: number
  longitude: number
  loadingOpens: string | null
  loadingCloses: string | null
}

export interface VehicleView {
  id: string
  name: string
  plate: string | null
  type: VehicleType
  capacity: number[]
  skills: VehicleSkill[]
  depotId: string
  fixedCostCents: number | null
  costPerKmCents: number | null
  status: 'ACTIVE' | 'MAINTENANCE'
  fuelType: FuelType
  /** Liters (kWh for electric) per 100 km */
  fuelPer100Km: number
  co2GramsPerKm: number
  /** Where it ends the day when that is not where it loads; null returns there */
  returnDepotId: string | null
}

export interface Shift {
  starts: string
  ends: string
}

export interface DriverView {
  id: string
  fullName: string
  phone: string | null
  licenseNumber: string | null
  licenseExpiresOn: string | null
  licenseExpiresSoon: boolean
  defaultVehicleId: string | null
  maxWorkMinutes: number
  shifts: Partial<Record<DayOfWeek, Shift>>
  /** DRIVER drives a truck; SALES_REP visits stores to take orders and takes no truck */
  role: WorkRole
  /** For a sales rep, the depot the day starts and ends at */
  homeDepotId: string | null
}

export type WorkRole = 'DRIVER' | 'SALES_REP'

export interface AssignmentView {
  vehicleId: string
  vehicleName: string
  plate: string | null
  depotId: string
  driverId: string | null
  driverName: string | null
  starts: string
  ends: string
  notes: string | null
}

export interface AvailabilityView {
  date: string
  saved: boolean
  assignments: AssignmentView[]
}
