import { api } from '../http'
import type {
  AutoOrderDay,
  AutoOrderSettings,
  SalesDayView,
  TerritoryPlan,
  TerritoryView,
  VisitFrequency,
  VisitPlanRequest,
  VisitPlanView,
} from '../types'

export const sales = {
  visitPlans: () => api<VisitPlanView[]>('/api/v1/sales/visit-plans'),
  saveVisitPlan: (locationId: string, body: VisitPlanRequest) =>
    api<VisitPlanView>(`/api/v1/sales/visit-plans/${locationId}`, { method: 'PUT', json: body }),
  deleteVisitPlan: (locationId: string) => api<void>(`/api/v1/sales/visit-plans/${locationId}`, { method: 'DELETE' }),
  /** Every active store location without a visit plan yet */
  addAllVisitPlans: (frequency: VisitFrequency, visitsPerWeek: number, visitMinutes: number) =>
    api<{ added: number }>('/api/v1/sales/visit-plans:add-all', { json: { frequency, visitsPerWeek, visitMinutes } }),
  territories: () => api<TerritoryPlan[]>('/api/v1/sales/territories'),
  territory: (id: string) => api<TerritoryView>(`/api/v1/sales/territories/${id}`),
  /** Starts drawing in the background; poll territory(id) until it is no longer SOLVING */
  solveTerritory: (maxVisitsPerDay: number, timeLimitSeconds: number) =>
    api<TerritoryView>('/api/v1/sales/territories', { json: { maxVisitsPerDay, timeLimitSeconds } }),
  applyTerritory: (id: string) => api<{ placed: number }>(`/api/v1/sales/territories/${id}/apply`, { method: 'POST' }),
  routes: (date: string) => api<SalesDayView>('/api/v1/sales/routes', { query: { date } }),
  buildRoutes: (date: string) => api<SalesDayView>('/api/v1/sales/routes:build', { method: 'POST', query: { date } }),
  /** The suggested orders of a delivery day; the next one without a date */
  autoOrders: (date?: string) => api<AutoOrderDay>('/api/v1/sales/auto-orders', { query: date ? { date } : undefined }),
  autoOrderSettings: () => api<AutoOrderSettings>('/api/v1/sales/auto-orders/settings'),
  saveAutoOrderSettings: (body: AutoOrderSettings) =>
    api<AutoOrderSettings>('/api/v1/sales/auto-orders/settings', { method: 'PUT', json: body }),
  sendAutoOrders: () => api<{ sent: number }>('/api/v1/sales/auto-orders:send', { method: 'POST' }),
}
