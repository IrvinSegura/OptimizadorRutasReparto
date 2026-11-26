import { api } from '../http'
import { importForm } from './forms'
import type {
  ArchivedCustomer,
  CustomerSummary,
  CustomerView,
  DayOfWeek,
  ImportReport,
  LocationView,
  NoticeLanguage,
  PageResult,
  ReviewQueue,
  TimeWindow,
  VehicleSkill,
} from '../types'

export interface LocationRequest {
  label?: string | null
  addressLine: string
  neighborhood?: string | null
  postalCode?: string | null
  city?: string | null
  state?: string | null
  latitude?: number | null
  longitude?: number | null
  serviceMinutes?: number | null
  accessNotes?: string | null
  requiredSkills?: VehicleSkill[]
  windows?: Partial<Record<DayOfWeek, TimeWindow[]>>
  preferredDriverId?: string | null
  preferredWindow?: TimeWindow | null
}

export const customers = {
  search: (q: string, page: number, size = 50) =>
    api<PageResult<CustomerSummary>>('/api/v1/customers', {
      query: { q, page, size },
    }),
  get: (id: string) => api<CustomerView>(`/api/v1/customers/${id}`),
  create: (body: {
    customer: {
      code: string
      name: string
      contactName?: string | null
      phone?: string | null
      email?: string | null
    }
    location: LocationRequest
  }) => api<{ id: string }>('/api/v1/customers', { json: body }),
  review: (limit = 100) =>
    api<ReviewQueue>('/api/v1/customers/locations/review', {
      query: { limit },
    }),
  /** Only how long a visit takes there, e.g. as past visits suggest */
  setServiceTime: (locationId: string, minutes: number) =>
    api<LocationView>(`/api/v1/customers/locations/${locationId}/service-time`, { method: 'PUT', json: { minutes } }),
  placeOnMap: (locationId: string, latitude: number, longitude: number) =>
    api<LocationView>(`/api/v1/customers/locations/${locationId}/point`, {
      method: 'PUT',
      json: { latitude, longitude },
    }),
  import: (file: File, dryRun: boolean, skipInvalid = false) =>
    api<ImportReport>('/api/v1/customers/import', {
      query: { dryRun, skipInvalid },
      form: importForm(file),
    }),
  update: (
    id: string,
    body: {
      code: string
      name: string
      contactName?: string | null
      phone?: string | null
      email?: string | null
      /** Left out keeps the current one */
      language?: NoticeLanguage
    },
  ) => api<CustomerView>(`/api/v1/customers/${id}`, { method: 'PUT', json: body }),
  /** Past orders and plans keep it */
  archive: (id: string) => api<void>(`/api/v1/customers/${id}`, { method: 'DELETE' }),
  archived: () => api<ArchivedCustomer[]>('/api/v1/customers/archived'),
  /** Comes back with its places, unless an active customer has its code */
  restore: (id: string) => api<void>(`/api/v1/customers/${id}/restore`, { method: 'POST' }),
  addLocation: (id: string, body: LocationRequest) =>
    api<LocationView>(`/api/v1/customers/${id}/locations`, { json: body }),
  updateLocation: (id: string, locationId: string, body: LocationRequest) =>
    api<LocationView>(`/api/v1/customers/${id}/locations/${locationId}`, {
      method: 'PUT',
      json: body,
    }),
  /** A customer keeps at least one */
  archiveLocation: (id: string, locationId: string) =>
    api<void>(`/api/v1/customers/${id}/locations/${locationId}`, {
      method: 'DELETE',
    }),
}
