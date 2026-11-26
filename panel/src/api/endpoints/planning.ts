import { api } from '../http'
import type {
  Explanation,
  RouteGeometry,
  ScenarioChanges,
  ScenarioDetail,
  ScenarioSummary,
  StopPlacements,
  WeightProfile,
} from '../types'

export const plans = {
  list: (date: string) => api<ScenarioSummary[]>('/api/v1/plans', { query: { date } }),
  create: (body: {
    serviceDate: string
    depotId?: string | null
    name?: string | null
    weightProfile: WeightProfile
    timeLimitSeconds: number
  }) => api<ScenarioDetail>('/api/v1/plans', { json: body }),
  get: (id: string) => api<ScenarioDetail>(`/api/v1/plans/${id}`),
  solve: (id: string) => api<ScenarioSummary>(`/api/v1/plans/${id}/solve`, { method: 'POST' }),
  stop: (id: string) => api<ScenarioSummary>(`/api/v1/plans/${id}/stop`, { method: 'POST' }),
  changes: (id: string) => api<ScenarioChanges>(`/api/v1/plans/${id}/changes`),
  /** Answers the scenario being optimized: a new one when the plan was published */
  refresh: (id: string) => api<ScenarioSummary>(`/api/v1/plans/${id}/refresh`, { method: 'POST' }),
  explanation: (id: string) => api<Explanation>(`/api/v1/plans/${id}/explanation`),
  placements: (id: string, visitId: string) =>
    api<StopPlacements>(`/api/v1/plans/${id}/stops/${encodeURIComponent(visitId)}/placements`),
  /** `vehicleId` null leaves the stop out; `position` null takes the best place */
  moveStop: (id: string, visitId: string, body: { vehicleId: string | null; position: number | null; pin: boolean }) =>
    api<ScenarioDetail>(`/api/v1/plans/${id}/stops/${encodeURIComponent(visitId)}/move`, { json: body }),
  pinStop: (id: string, visitId: string, pinned: boolean) =>
    api<ScenarioDetail>(`/api/v1/plans/${id}/stops/${encodeURIComponent(visitId)}/pin`, { json: { pinned } }),
  lockRoute: (id: string, vehicleId: string, locked: boolean) =>
    api<ScenarioDetail>(`/api/v1/plans/${id}/routes/${vehicleId}/lock`, {
      json: { locked },
    }),
  geometry: (id: string) => api<RouteGeometry[]>(`/api/v1/plans/${id}/geometry`),
  publish: (id: string) => api<ScenarioSummary>(`/api/v1/plans/${id}/publish`, { method: 'POST' }),
  unpublish: (id: string) => api<ScenarioSummary>(`/api/v1/plans/${id}/unpublish`, { method: 'POST' }),
  archive: (id: string) => api<void>(`/api/v1/plans/${id}`, { method: 'DELETE' }),
  routeSheetPath: (id: string, vehicleId: string) => `/api/v1/plans/${id}/routes/${vehicleId}/route-sheet.pdf`,
  manifestPath: (id: string, vehicleId: string) => `/api/v1/plans/${id}/routes/${vehicleId}/manifest.pdf`,
  allRoutesPath: (id: string) => `/api/v1/plans/${id}/route-sheets.pdf`,
}
