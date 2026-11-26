import { api } from '../http'
import type {
  AnalyticsSummary,
  AnalyticsZone,
  CustomerResult,
  DemandSuggestions,
  DriverResult,
  HeatKind,
  Heatmap,
  LocationSuggestion,
  ServiceTimeSuggestion,
  TrafficSuggestion,
} from '../types'

export const analytics = {
  summary: (from: string, to: string) => api<AnalyticsSummary>('/api/v1/analytics/summary', { query: { from, to } }),
  drivers: (from: string, to: string) => api<DriverResult[]>('/api/v1/analytics/drivers', { query: { from, to } }),
  zones: (from: string, to: string) => api<AnalyticsZone[]>('/api/v1/analytics/zones', { query: { from, to } }),
  customers: (from: string, to: string) =>
    api<CustomerResult[]>('/api/v1/analytics/customers', {
      query: { from, to },
    }),
  heatmap: (from: string, to: string, kind: HeatKind) =>
    api<Heatmap>('/api/v1/analytics/heatmap', { query: { from, to, kind } }),
  /** Places whose recent visits take noticeably longer or shorter than planned */
  serviceTimeSuggestions: () => api<ServiceTimeSuggestion[]>('/api/v1/analytics/suggestions/service-times'),
  dismissServiceTime: (locationId: string) =>
    api<void>(`/api/v1/analytics/suggestions/service-times/${locationId}/dismiss`, { method: 'POST' }),
  /** Places expected to order on the day (tomorrow by default) that have not ordered yet */
  demandSuggestions: (date?: string) =>
    api<DemandSuggestions>('/api/v1/analytics/suggestions/demand', { query: { date } }),
  dismissDemand: (locationId: string, date: string) =>
    api<void>(`/api/v1/analytics/suggestions/demand/${locationId}/dismiss`, { method: 'POST', query: { date } }),
  /** Places whose recent proofs agree on a spot noticeably away from their point */
  locationSuggestions: () => api<LocationSuggestion[]>('/api/v1/analytics/suggestions/locations'),
  dismissLocation: (locationId: string) =>
    api<void>(`/api/v1/analytics/suggestions/locations/${locationId}/dismiss`, { method: 'POST' }),
  /** Learned traffic factors, whether they apply and their before and after */
  traffic: () => api<TrafficSuggestion>('/api/v1/analytics/suggestions/traffic'),
  learnTraffic: () => api<TrafficSuggestion>('/api/v1/analytics/suggestions/traffic/learn', { method: 'POST' }),
  setTrafficEnabled: (enabled: boolean) =>
    api<TrafficSuggestion>('/api/v1/analytics/suggestions/traffic/activation', { method: 'PUT', json: { enabled } }),
  exportPath: (from: string, to: string) =>
    `/api/v1/analytics/export.xlsx?from=${encodeURIComponent(from)}&to=${encodeURIComponent(to)}`,
}
