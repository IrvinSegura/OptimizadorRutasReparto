import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { History, Pencil, Plus, RotateCw, Send, Trash2, Webhook } from 'lucide-react'
import { useState } from 'react'
import { integrations } from '../api/endpoints'
import type { WebhookView } from '../api/types'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, EmptyState, ErrorMessage, Spinner } from '../components/ui'
import { tr } from '../lib/i18n'
import { DeliveryHistory } from './DeliveryHistory'
import { EVENTS, deliveryState, eventLabel } from './integrations'
import { DeleteWebhookDialog, RotateDialog, WebhookDialog } from './WebhookDialogs'

export function Webhooks() {
  const queryClient = useQueryClient()
  const toast = useToast()
  const list = useQuery({
    queryKey: ['integrations', 'webhooks'],
    queryFn: integrations.webhooks,
  })
  const [editing, setEditing] = useState<WebhookView | 'new' | null>(null)
  const [history, setHistory] = useState<WebhookView | null>(null)
  const [rotating, setRotating] = useState<WebhookView | null>(null)
  const [deleting, setDeleting] = useState<WebhookView | null>(null)
  const refresh = () => queryClient.invalidateQueries({ queryKey: ['integrations', 'webhooks'] })

  const test = useMutation({
    mutationFn: (webhook: WebhookView) => integrations.test(webhook.id),
    onSuccess: (delivery) => {
      const state = deliveryState(delivery)
      if (delivery.status === 'SUCCEEDED') {
        toast.success(tr('Prueba entregada', 'Test delivered'), state.detail)
      } else {
        toast.error(tr('La prueba no llegó', 'The test did not arrive'), state.detail)
      }
      void refresh()
    },
  })

  return (
    <div className="stack">
      <div className="integrations-toolbar">
        <p className="muted">
          {tr(
            'Cada aviso es un POST con JSON firmado. Si tu sistema no responde 2xx, se reintenta durante casi un día.',
            'Each notification is a POST with signed JSON. If your system does not answer 2xx, it is retried for almost a day.',
          )}
        </p>
        <button type="button" onClick={() => setEditing('new')}>
          <Plus />
          {tr('Agregar webhook', 'Add webhook')}
        </button>
      </div>
      <ErrorMessage error={list.error ?? test.error} />
      {list.isPending ? (
        <Spinner />
      ) : (list.data ?? []).length === 0 ? (
        <EmptyState icon={Webhook} title={tr('Sin webhooks todavía', 'No webhooks yet')}>
          {tr(
            'Agrega la dirección de tu sistema y elige qué avisos quiere recibir.',
            'Add your system’s address and choose which notifications it should receive.',
          )}
        </EmptyState>
      ) : (
        <ul className="webhook-list">
          {(list.data ?? []).map((webhook) => {
            const latest = webhook.latestDelivery ? deliveryState(webhook.latestDelivery) : null
            return (
              <li key={webhook.id} className="card webhook-card">
                <div className="webhook-head">
                  <span className="webhook-title">
                    <code className="clip" title={webhook.url}>
                      {webhook.url}
                    </code>
                    {webhook.description && <span className="muted clip">{webhook.description}</span>}
                  </span>
                  {webhook.active ? <Badge tone="success">{tr('Activo', 'Active')}</Badge> : <Badge>{tr('Apagado', 'Off')}</Badge>}
                </div>
                <div className="webhook-events">
                  {webhook.events.map((event) => (
                    <Badge key={event} plain title={EVENTS[event].hint}>
                      {EVENTS[event].label}
                    </Badge>
                  ))}
                </div>
                <p className="webhook-latest">
                  {latest && webhook.latestDelivery ? (
                    <>
                      <Badge tone={latest.tone}>{latest.label}</Badge>
                      <span className="muted">
                        {tr('Último', 'Latest')}: {eventLabel(webhook.latestDelivery.eventType)} · {latest.detail}
                      </span>
                    </>
                  ) : (
                    <span className="muted">{tr('Todavía no se le ha mandado nada.', 'Nothing has been sent to it yet.')}</span>
                  )}
                </p>
                <div className="webhook-actions">
                  <button type="button" className="secondary sm" onClick={() => setHistory(webhook)}>
                    <History />
                    {tr('Historial', 'History')}
                  </button>
                  <button
                    type="button"
                    className="secondary sm"
                    disabled={!webhook.active || test.isPending}
                    title={
                      webhook.active
                        ? tr('Manda un aviso de prueba ahora y muestra qué respondió', 'Sends a test notification now and shows what it answered')
                        : tr('Enciéndelo para probarlo', 'Turn it on to test it')
                    }
                    onClick={() => test.mutate(webhook)}
                  >
                    {test.isPending && test.variables?.id === webhook.id ? <ButtonSpinner /> : <Send />}
                    {tr('Enviar prueba', 'Send test')}
                  </button>
                  <button type="button" className="secondary sm" onClick={() => setEditing(webhook)}>
                    <Pencil />
                    {tr('Editar', 'Edit')}
                  </button>
                  <button type="button" className="secondary sm" onClick={() => setRotating(webhook)}>
                    <RotateCw />
                    {tr('Nuevo secreto', 'New secret')}
                  </button>
                  <button
                    type="button"
                    className="icon-button danger"
                    title={tr('Eliminar webhook', 'Delete webhook')}
                    aria-label={tr(`Eliminar el webhook ${webhook.url}`, `Delete the webhook ${webhook.url}`)}
                    onClick={() => setDeleting(webhook)}
                  >
                    <Trash2 />
                  </button>
                </div>
              </li>
            )
          })}
        </ul>
      )}
      <SignatureHelp />

      {editing && (
        <WebhookDialog
          webhook={editing === 'new' ? null : editing}
          onClose={() => setEditing(null)}
          onSaved={() => void refresh()}
        />
      )}
      {history && (
        <DeliveryHistory webhook={history} onClose={() => setHistory(null)} onChanged={() => void refresh()} />
      )}
      {rotating && <RotateDialog webhook={rotating} onClose={() => setRotating(null)} />}
      {deleting && (
        <DeleteWebhookDialog
          webhook={deleting}
          onClose={() => setDeleting(null)}
          onDeleted={() => {
            setDeleting(null)
            void refresh()
          }}
        />
      )}
    </div>
  )
}

export function SignatureHelp() {
  return (
    <details className="card integrations-help">
      <summary>{tr('Cómo validar que el aviso viene de nosotros', 'How to check that a notification comes from us')}</summary>
      <div className="stack">
        <p>
          {tr('Cada POST trae', 'Each POST carries')} <code>X-Webhook-Event</code>, <code>X-Webhook-Id</code>{' '}
          {tr(
            '(el mismo en cada reintento, para no procesarlo dos veces) y',
            '(the same on every retry, so you do not process it twice) and',
          )}{' '}
          <code>X-Webhook-Signature</code> {tr('con la forma', 'in the form')} <code>t=1700000000,v1=…</code>.
        </p>
        <p>
          {tr('Calcula HMAC-SHA256 con tu secreto sobre', 'Compute HMAC-SHA256 with your secret over')}{' '}
          <code>{tr('<t>.<cuerpo>', '<t>.<body>')}</code> {tr('y compáralo con', 'and compare it with')} <code>v1</code>;{' '}
          {tr('rechaza los avisos con', 'reject notifications with a')} <code>t</code>{' '}
          {tr('de hace más de 5 minutos.', 'older than 5 minutes.')}
        </p>
        <pre className="integrations-code">{`const [t, v1] = header.split(',').map((part) => part.split('=')[1])
export const expected = crypto.createHmac('sha256', secret).update(\`\${t}.\${rawBody}\`).digest('hex')
export const valid = crypto.timingSafeEqual(Buffer.from(v1), Buffer.from(expected))
  && Date.now() / 1000 - Number(t) < 300`}</pre>
      </div>
    </details>
  )
}
