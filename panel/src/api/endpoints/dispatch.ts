import { api } from '../http'
import type {
  DriverChat,
  DriverChatInboxItem,
  IncidentInboxItem,
  IncidentStatus,
  IncidentThread,
  IncidentView,
  InsertionOptions,
  ProofView,
  RedistributionProposal,
  RouteDetail,
  RouteProposal,
  RouteSummary,
  StopView,
} from '../types'

export const dispatch = {
  routes: (date: string) => api<RouteSummary[]>('/api/v1/routes', { query: { date } }),
  route: (id: string) => api<RouteDetail>(`/api/v1/routes/${id}`),
  proof: (stopId: string) => api<ProofView>(`/api/v1/stops/${stopId}/proof`),
  reviewProof: (stopId: string) => api<void>(`/api/v1/stops/${stopId}/proof/review`, { method: 'POST' }),
  reassign: (stopId: string, routeId: string) =>
    api<StopView>(`/api/v1/stops/${stopId}/reassign`, { json: { routeId } }),
  cancel: (stopId: string, reason: string | null) =>
    api<StopView>(`/api/v1/stops/${stopId}/cancel`, { json: { reason } }),
  /** A better order for the stops still ahead on the route */
  reoptimization: (routeId: string) => api<RouteProposal>(`/api/v1/routes/${routeId}/reoptimization`),
  /** The day's unfinished routes whose remaining stops can improve, biggest gain first */
  reoptimizationOfDay: (date: string) => api<RouteProposal[]>('/api/v1/routes/reoptimization', { query: { date } }),
  /** Puts the stops ahead in that order; 409 ROUTE_CHANGED if they changed meanwhile */
  applyReoptimization: (routeId: string, order: string[]) =>
    api<RouteProposal>(`/api/v1/routes/${routeId}/reoptimization`, {
      json: { order },
    }),
  /** Which other route of the day takes each pending stop of a vehicle that cannot go on */
  redistribution: (routeId: string) => api<RedistributionProposal>(`/api/v1/routes/${routeId}/redistribution`),
  /** Moves the stops as proposed; 409 ROUTE_CHANGED if any route changed meanwhile */
  applyRedistribution: (routeId: string, routes: { routeId: string; order: string[] }[]) =>
    api<RedistributionProposal>(`/api/v1/routes/${routeId}/redistribution`, {
      json: { routes },
    }),
  insertionOptions: (orderId: string) => api<InsertionOptions>(`/api/v1/orders/${orderId}/insertion-options`),
  addToRoute: (orderId: string, routeId: string) =>
    api<StopView>(`/api/v1/orders/${orderId}/add-to-route`, {
      json: { routeId },
    }),
  incidents: (date: string, status?: IncidentStatus) =>
    api<IncidentView[]>('/api/v1/incidents', { query: { date, status } }),
  resolveIncident: (id: string, notes: string | null) =>
    api<IncidentView>(`/api/v1/incidents/${id}/resolve`, { json: { notes } }),
  /** The conversations with drivers about the incidents of those days, latest activity first; 31 days at most. */
  incidentThreads: (from: string, to: string) =>
    api<IncidentInboxItem[]>('/api/v1/incident-threads', {
      query: { from, to },
    }),
  incidentThread: (id: string) => api<IncidentThread>(`/api/v1/incidents/${id}/messages`),
  postIncidentMessage: (id: string, messageId: string, body: string) =>
    api<IncidentThread>(`/api/v1/incidents/${id}/messages`, {
      json: { id: messageId, body },
    }),
  /** For the driver who cannot: delivered in full, or not delivered and why */
  recordOutcome: (stopId: string, delivered: boolean, reason: string | null, notes: string | null) =>
    api<StopView>(`/api/v1/stops/${stopId}/outcome`, {
      json: { delivered, reason, notes },
    }),
  /** Finishes a route left open; its open stops close as not delivered with that reason */
  closeRoute: (routeId: string, reason: string | null, notes: string | null) =>
    api<RouteSummary>(`/api/v1/routes/${routeId}/close`, {
      json: { reason, notes },
    }),
  /** Routes of the month before that day that nobody finished, oldest first */
  unfinished: (before: string) => api<RouteSummary[]>('/api/v1/routes/unfinished', { query: { before } }),
  /** The general conversations with drivers of those days, latest activity first; 31 days at most */
  driverChats: (from: string, to: string) =>
    api<DriverChatInboxItem[]>('/api/v1/driver-chats', { query: { from, to } }),
  driverChat: (driverId: string, date: string) =>
    api<DriverChat>(`/api/v1/drivers/${driverId}/messages`, {
      query: { date },
    }),
  /** Writes in today's conversation; the driver's phone is told */
  postDriverMessage: (driverId: string, messageId: string, body: string) =>
    api<DriverChat>(`/api/v1/drivers/${driverId}/messages`, {
      json: { id: messageId, body },
    }),
}
