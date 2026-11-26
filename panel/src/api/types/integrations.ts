// API keys and webhooks.

export type ApiScope = 'orders:read' | 'orders:write' | 'routes:read'

/** An API key as listed: only its first characters, never the whole key */
export interface ApiKeyView {
  id: string
  name: string
  prefix: string
  scopes: ApiScope[]
  createdAt: string
  lastUsedAt: string | null
  revokedAt: string | null
}

/** The answer that makes a key: the whole key is in it this once */
export interface IssuedKey {
  apiKey: ApiKeyView
  key: string
}

export type WebhookEvent =
  'order.delivered' | 'order.failed' | 'route.started' | 'route.completed' | 'stop.running_late'

export type DeliveryStatus = 'PENDING' | 'SUCCEEDED' | 'FAILED'

/** One thing sent (or to send) to a webhook; nextAttemptAt only while pending */
export interface DeliveryView {
  id: string
  eventId: string
  eventType: WebhookEvent | 'ping'
  status: DeliveryStatus
  attempts: number
  nextAttemptAt: string | null
  responseStatus: number | null
  lastError: string | null
  createdAt: string
  deliveredAt: string | null
  payload: string
}

export interface WebhookView {
  id: string
  url: string
  description: string | null
  events: WebhookEvent[]
  active: boolean
  createdAt: string
  latestDelivery: DeliveryView | null
}

/** The answer that adds a webhook: its signing secret is in it this once */
export interface CreatedWebhook {
  webhook: WebhookView
  secret: string
}
