import { api } from '../http'
import type {
  ApiKeyView,
  ApiScope,
  CreatedWebhook,
  DeliveryView,
  IssuedKey,
  PageResult,
  WebhookEvent,
  WebhookView,
} from '../types'

export interface WebhookRequest {
  url: string
  description: string | null
  events: WebhookEvent[]
  /** Left out keeps it on */
  active?: boolean
}

/** API keys and webhooks, for owners and administrators */
export const integrations = {
  apiKeys: () => api<ApiKeyView[]>('/api/v1/integrations/api-keys'),
  createApiKey: (name: string, scopes: ApiScope[]) =>
    api<IssuedKey>('/api/v1/integrations/api-keys', { json: { name, scopes } }),
  revokeApiKey: (id: string) => api<void>(`/api/v1/integrations/api-keys/${id}`, { method: 'DELETE' }),
  webhooks: () => api<WebhookView[]>('/api/v1/integrations/webhooks'),
  createWebhook: (body: WebhookRequest) => api<CreatedWebhook>('/api/v1/integrations/webhooks', { json: body }),
  updateWebhook: (id: string, body: WebhookRequest) =>
    api<WebhookView>(`/api/v1/integrations/webhooks/${id}`, {
      method: 'PUT',
      json: body,
    }),
  deleteWebhook: (id: string) => api<void>(`/api/v1/integrations/webhooks/${id}`, { method: 'DELETE' }),
  rotateSecret: (id: string) =>
    api<{ secret: string }>(`/api/v1/integrations/webhooks/${id}/secret`, {
      method: 'POST',
    }),
  test: (id: string) =>
    api<DeliveryView>(`/api/v1/integrations/webhooks/${id}/test`, {
      method: 'POST',
    }),
  deliveries: (id: string, page = 0, size = 50) =>
    api<PageResult<DeliveryView>>(`/api/v1/integrations/webhooks/${id}/deliveries`, { query: { page, size } }),
  retry: (deliveryId: string) =>
    api<DeliveryView>(`/api/v1/integrations/webhooks/deliveries/${deliveryId}/retry`, { method: 'POST' }),
}
