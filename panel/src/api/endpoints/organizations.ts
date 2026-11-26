import { api } from '../http'
import type {
  Brand,
  OrganizationView,
} from '../types'

export interface SettingsRequest {
  timeZone: string
  currency: string
  locale: string
  capacityDimensions: OrganizationView['capacityDimensions']
  costPerKmCents: number
  costPerHourCents: number
  vehicleFixedCostCents: number
  geofenceRadiusMeters: number
  windowToleranceMinutes: number
  requirePhoto: boolean
  requireSignature: boolean
  cashOnDelivery: boolean
  locationRetentionDays: number
}

export const organization = {
  get: () => api<OrganizationView>('/api/v1/organization'),
  /** The phone customers see on their tracking page and drivers call from the app */
  contact: () => api<{ phone: string | null }>('/api/v1/organization/contact'),
  changeContact: (phone: string | null) =>
    api<{ phone: string | null }>('/api/v1/organization/contact', {
      method: 'PUT',
      json: { phone },
    }),
  rename: (name: string) =>
    api<{ name: string }>('/api/v1/organization/name', {
      method: 'PUT',
      json: { name },
    }),
  /** The color and logo customers see on their tracking page */
  brand: () => api<Brand>('/api/v1/organization/brand'),
  changeBrandColor: (color: string | null) =>
    api<Brand>('/api/v1/organization/brand/color', {
      method: 'PUT',
      json: { color },
    }),
  uploadLogo: (file: Blob) => api<Brand>('/api/v1/organization/brand/logo', { method: 'PUT', file }),
  removeLogo: () => api<Brand>('/api/v1/organization/brand/logo', { method: 'DELETE' }),
  updateSettings: (body: SettingsRequest) =>
    api<OrganizationView>('/api/v1/organization/settings', {
      method: 'PUT',
      json: body,
    }),
}
