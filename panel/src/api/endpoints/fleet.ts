import { api } from '../http'
import type {
  ArchivedFleetItem,
  AvailabilityView,
  DayOfWeek,
  DeliveryZoneView,
  DepotView,
  DriverView,
  Shift,
  VehicleSkill,
  VehicleType,
  VehicleView,
  WorkRole,
  ZoneView,
} from '../types'

export interface DepotRequest {
  name: string
  address?: string | null
  latitude: number
  longitude: number
  loadingOpens?: string | null
  loadingCloses?: string | null
}

export interface VehicleRequest {
  name: string
  plate?: string | null
  type: string
  capacity: number[]
  skills: VehicleSkill[]
  depotId: string
  fixedCostCents?: number | null
  costPerKmCents?: number | null
  status: string
  /** Null takes the usual one of the type */
  fuelType?: string | null
  /** Liters (kWh for electric) per 100 km; null takes the usual one of the type, only with its usual fuel */
  fuelPer100Km?: number | null
  /** Null returns to the depot it loads at */
  returnDepotId?: string | null
}

export interface DriverRequest {
  fullName: string
  phone?: string | null
  licenseNumber?: string | null
  licenseExpiresOn?: string | null
  defaultVehicleId?: string | null
  maxWorkMinutes: number
  shifts: Partial<Record<DayOfWeek, Shift>>
  role?: WorkRole
  homeDepotId?: string | null
}

export interface DeliveryZoneRequest {
  name: string
  /** #rrggbb; left out, a new zone takes the next color */
  color?: string
  area: { latitude: number; longitude: number }[]
}

export interface ZoneRequest {
  name: string
  area: { latitude: number; longitude: number }[]
  blockedTypes: VehicleType[]
  restrictedFrom: string | null
  restrictedTo: string | null
}

export const fleet = {
  depots: () => api<DepotView[]>('/api/v1/depots'),
  createDepot: (body: DepotRequest) => api<DepotView>('/api/v1/depots', { json: body }),
  updateDepot: (id: string, body: DepotRequest) =>
    api<DepotView>(`/api/v1/depots/${id}`, { method: 'PUT', json: body }),
  /** Only a depot without vehicles */
  archiveDepot: (id: string) => api<void>(`/api/v1/depots/${id}`, { method: 'DELETE' }),
  vehicles: () => api<VehicleView[]>('/api/v1/vehicles'),
  createVehicle: (body: VehicleRequest) => api<VehicleView>('/api/v1/vehicles', { json: body }),
  updateVehicle: (id: string, body: VehicleRequest) =>
    api<VehicleView>(`/api/v1/vehicles/${id}`, { method: 'PUT', json: body }),
  archiveVehicle: (id: string) => api<void>(`/api/v1/vehicles/${id}`, { method: 'DELETE' }),
  drivers: () => api<DriverView[]>('/api/v1/drivers'),
  createDriver: (body: DriverRequest) => api<DriverView>('/api/v1/drivers', { json: body }),
  updateDriver: (id: string, body: DriverRequest) =>
    api<DriverView>(`/api/v1/drivers/${id}`, { method: 'PUT', json: body }),
  archiveDriver: (id: string) => api<void>(`/api/v1/drivers/${id}`, { method: 'DELETE' }),
  /** Depots, vehicles and drivers archived, the latest first */
  archived: () => api<ArchivedFleetItem[]>('/api/v1/fleet/archived'),
  restore: (catalog: ArchivedFleetItem['catalog'], id: string) => {
    const path = catalog === 'DEPOT' ? 'depots' : catalog === 'VEHICLE' ? 'vehicles' : 'drivers'
    return api<void>(`/api/v1/${path}/${id}/restore`, { method: 'POST' })
  },
  availability: (date: string) => api<AvailabilityView>(`/api/v1/availability/${date}`),
  saveAvailability: (
    date: string,
    assignments: {
      vehicleId: string
      driverId: string | null
      starts: string
      ends: string
      notes: string | null
    }[],
  ) =>
    api<AvailabilityView>(`/api/v1/availability/${date}`, {
      method: 'PUT',
      json: { assignments },
    }),
  zones: () => api<ZoneView[]>('/api/v1/zones'),
  createZone: (body: ZoneRequest) => api<ZoneView>('/api/v1/zones', { json: body }),
  deliveryZones: () => api<DeliveryZoneView[]>('/api/v1/delivery-zones'),
  createDeliveryZone: (body: DeliveryZoneRequest) => api<DeliveryZoneView>('/api/v1/delivery-zones', { json: body }),
  updateDeliveryZone: (id: string, body: DeliveryZoneRequest) =>
    api<DeliveryZoneView>(`/api/v1/delivery-zones/${id}`, { method: 'PUT', json: body }),
  archiveDeliveryZone: (id: string) => api<void>(`/api/v1/delivery-zones/${id}`, { method: 'DELETE' }),
  updateZone: (id: string, body: ZoneRequest) => api<ZoneView>(`/api/v1/zones/${id}`, { method: 'PUT', json: body }),
  archiveZone: (id: string) => api<void>(`/api/v1/zones/${id}`, { method: 'DELETE' }),
}
