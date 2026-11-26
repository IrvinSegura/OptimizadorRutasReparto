import { api } from '../http'
import type {
  AlertView,
  CustomerRequestView,
  NoticeKind,
  NoticeLanguage,
  NoticeView,
  NotificationSettingsView,
  RatingView,
  ReplyView,
  StopNotices,
  WhatsAppChannelView,
} from '../types'

export interface TemplateRequest {
  kind: NoticeKind
  language: NoticeLanguage
  enabled: boolean
  whatsappTemplate: string
  whatsappLanguage: string
  emailSubject: string
  emailBody: string
}

export const notifications = {
  /** The store's own link (suggested order, orders and deliveries, problems), valid 60 more days */
  storeLink: (locationId: string) =>
    api<{ url: string; expiresAt: string }>(`/api/v1/notifications/store-links/${locationId}`, { method: 'POST' }),
  /** Ends the store's link at once (forwarded to the wrong person); its next notice or share carries a new one */
  revokeStoreLink: (locationId: string) =>
    api<void>(`/api/v1/notifications/store-links/${locationId}`, { method: 'DELETE' }),
  settings: () => api<NotificationSettingsView>('/api/v1/notifications/settings'),
  saveSettings: (body: {
    emailEnabled: boolean
    replyTo: string | null
    alertWhatsapp: string | null
    alertEmail: string | null
    templates: TemplateRequest[]
  }) =>
    api<NotificationSettingsView>('/api/v1/notifications/settings', {
      method: 'PUT',
      json: body,
    }),
  connectWhatsApp: (body: {
    phoneNumberId: string
    displayPhoneNumber: string | null
    accessToken: string | null
    appSecret: string | null
    enabled: boolean
  }) =>
    api<WhatsAppChannelView>('/api/v1/notifications/whatsapp', {
      method: 'PUT',
      json: body,
    }),
  disconnectWhatsApp: () => api<void>('/api/v1/notifications/whatsapp', { method: 'DELETE' }),
  day: (date: string) => api<NoticeView[]>('/api/v1/notifications', { query: { date } }),
  stop: (stopId: string) => api<StopNotices>(`/api/v1/notifications/stops/${stopId}`),
  ratings: (date: string) => api<RatingView[]>('/api/v1/ratings', { query: { date } }),
}

export const alerts = {
  day: (date: string) => api<AlertView[]>('/api/v1/alerts', { query: { date } }),
  acknowledge: (id: string) => api<void>(`/api/v1/alerts/${id}/acknowledgement`, { method: 'POST' }),
  /** What stores asked or reported about the deliveries of those days, newest first; 31 days at most. */
  requests: (from: string, to: string) =>
    api<CustomerRequestView[]>('/api/v1/customer-requests', {
      query: { from, to },
    }),
  /** Answers what the customer asked or reported; it reaches them by WhatsApp or email and on their page. */
  reply: (requestId: string, reply: string) =>
    api<ReplyView>(`/api/v1/customer-requests/${requestId}/reply`, {
      json: { reply },
    }),
}
