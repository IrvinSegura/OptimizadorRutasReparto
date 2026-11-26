// What customers are told and the dispatchers' alerts.

export type NoticeKind =
  | 'ROUTE_STARTED'
  | 'NEXT_STOP'
  | 'DELIVERED'
  | 'FAILED'
  | 'OFFICE_REPLY'
  | 'ETA_CHANGED'
  | 'DISPATCH_ALERT'
  | 'SUGGESTED_ORDER'
export type NoticeLanguage = 'es' | 'en'
export type NoticeChannel = 'WHATSAPP' | 'EMAIL'
export type NoticeStatus = 'QUEUED' | 'SENT' | 'DELIVERED' | 'READ' | 'FAILED' | 'SKIPPED'

export interface NoticeTemplateView {
  kind: NoticeKind
  language: NoticeLanguage
  enabled: boolean
  whatsappTemplate: string
  whatsappLanguage: string
  emailSubject: string
  emailBody: string
  /** What the approved WhatsApp template's {{1}}, {{2}}... receive, in order */
  parameters: string[]
  customized: boolean
}

export interface WhatsAppChannelView {
  phoneNumberId: string
  displayPhoneNumber: string | null
  enabled: boolean
  webhookUrl: string
  verifyToken: string
  updatedAt: string
}

export interface NotificationSettingsView {
  emailEnabled: boolean
  replyTo: string | null
  /** A dispatcher's WhatsApp that receives every alert; null for none */
  alertWhatsapp: string | null
  /** An address that receives every alert; null for none */
  alertEmail: string | null
  /** Every kind in every language */
  templates: NoticeTemplateView[]
  whatsapp: WhatsAppChannelView | null
  variables: string[]
  languages: NoticeLanguage[]
}

export interface NoticeView {
  id: string
  stopId: string
  routeId: string
  serviceDate: string
  customerName: string | null
  kind: NoticeKind
  channel: NoticeChannel
  /** Masked */
  recipient: string
  status: NoticeStatus
  attempts: number
  lastError: string | null
  createdAt: string
  sentAt: string | null
  /** Email only */
  subject: string | null
  /** What the customer read; for WhatsApp, a summary of the template and its values */
  body: string | null
  /** WhatsApp only */
  templateName: string | null
  /** WhatsApp only: each template variable with its value, in the template's order */
  templateValues: Record<string, string>
}

export interface RatingView {
  stopId: string
  routeId: string
  serviceDate: string
  customerName: string | null
  score: number
  comment: string | null
  createdAt: string
}

export interface StopNotices {
  notices: NoticeView[]
  rating: RatingView | null
}

export type AlertKind =
  | 'RUNNING_LATE'
  | 'OFF_ROUTE'
  | 'OUTSIDE_GEOFENCE'
  | 'STOP_FAILED'
  | 'CUSTOMER_REQUEST'
  | 'VEHICLE_CHECK'

/** What a customer asked from their tracking page; the alert's reason */
export type CustomerRequestKind = 'NOT_AVAILABLE' | 'RESCHEDULE' | 'INSTRUCTIONS' | 'PROBLEM'

export interface AlertView {
  id: string
  serviceDate: string
  routeId: string
  stopId: string | null
  kind: AlertKind
  vehicleName: string
  customerName: string | null
  minutesLate: number | null
  distanceMeters: number | null
  /** STOP_FAILED: the failure reason; CUSTOMER_REQUEST: what the customer asked */
  reason: string | null
  /** CUSTOMER_REQUEST: what the customer wrote, and the day they prefer */
  detail: string | null
  createdAt: string
  acknowledgedAt: string | null
  /** When what it warned about ended by itself: the stop was delivered or closed, the route finished */
  resolvedAt: string | null
  /** CUSTOMER_REQUEST: the request to answer */
  requestId: string | null
  /** What the office answered the customer, once it did */
  reply: string | null
  repliedAt: string | null
}

/** What a store asked or reported from its tracking page, in the office's inbox. */
export interface CustomerRequestView {
  id: string
  stopId: string
  routeId: string
  serviceDate: string
  customerName: string | null
  vehicleName: string | null
  kind: CustomerRequestKind
  message: string | null
  /** RESCHEDULE: the day they prefer */
  preferredDate: string | null
  createdAt: string
  reply: string | null
  repliedAt: string | null
  /** Its alert in Monitoring */
  alertId: string | null
  /** When someone marked it as seen or answered it */
  seenAt: string | null
  /** Nobody answered yet; marking it as seen does not settle it */
  pending: boolean
}

/** The office's answer to a customer, and where it was sent; no channels means the customer has none. */
export interface ReplyView {
  requestId: string
  reply: string
  repliedAt: string
  channels: ('WHATSAPP' | 'EMAIL')[]
}
