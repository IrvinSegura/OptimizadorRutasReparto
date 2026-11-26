import { api } from '../http'
import type {
  RouteTracking,
  VehiclePosition,
} from '../types'

export const tracking = {
  positions: (date: string) => api<VehiclePosition[]>('/api/v1/tracking/positions', { query: { date } }),
  route: (id: string) => api<RouteTracking>(`/api/v1/tracking/routes/${id}`),
  eventsPath: (date: string) => `/api/v1/tracking/events?date=${date}`,
}
