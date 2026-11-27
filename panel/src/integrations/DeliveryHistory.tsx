import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { History, RefreshCw } from 'lucide-react'
import { useState } from 'react'
import { integrations } from '../api/endpoints'
import type { DeliveryView, WebhookView } from '../api/types'
import { Drawer } from '../components/Drawer'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, Empty, ErrorMessage, Pager, Spinner } from '../components/ui'
import { dateTime } from '../lib/format'
import { tr } from '../lib/i18n'
import { deliveryState, eventLabel, prettyPayload } from './integrations'

const HISTORY_SIZE = 25

export function DeliveryHistory({
  webhook,
  onClose,
  onChanged,
}: {
  webhook: WebhookView
  onClose: () => void
  onChanged: () => void
}) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const [page, setPage] = useState(0)
  const key = ['integrations', 'deliveries', webhook.id, page]
  const deliveries = useQuery({
    queryKey: key,
    queryFn: () => integrations.deliveries(webhook.id, page, HISTORY_SIZE),
    refetchInterval: 15_000,
  })
  const retry = useMutation({
    mutationFn: (delivery: DeliveryView) => integrations.retry(delivery.id),
    onSuccess: (delivery) => {
      if (delivery.status === 'SUCCEEDED') {
        toast.success(tr('Reenviado', 'Resent'), deliveryState(delivery).detail)
      } else {
        toast.error(tr('Tampoco llegó esta vez', 'It did not arrive this time either'), deliveryState(delivery).detail)
      }
      void queryClient.invalidateQueries({
        queryKey: ['integrations', 'deliveries', webhook.id],
      })
      onChanged()
    },
  })

  return (
    <Drawer
      title={tr('Historial de envíos', 'Delivery history')}
      subtitle={<code className="clip">{webhook.url}</code>}
      lead={<History />}
      onClose={onClose}
      footer={
        deliveries.data && deliveries.data.total > HISTORY_SIZE ? (
          <Pager page={page} size={HISTORY_SIZE} total={deliveries.data.total} onPage={setPage} />
        ) : undefined
      }
    >
      <p className="muted">
        {tr(
          'Se guardan 30 días. Lo que falló se puede reenviar con el mismo id.',
          'Kept for 30 days. What failed can be resent with the same id.',
        )}
      </p>
      <ErrorMessage error={deliveries.error ?? retry.error} />
      {deliveries.isPending ? (
        <Spinner />
      ) : (deliveries.data?.items ?? []).length === 0 ? (
        <Empty icon={History}>{tr('Todavía no se le ha mandado nada.', 'Nothing has been sent to it yet.')}</Empty>
      ) : (
        <ul className="list delivery-list">
          {(deliveries.data?.items ?? []).map((delivery) => {
            const state = deliveryState(delivery)
            const retriable = delivery.status === 'FAILED' || (delivery.status === 'PENDING' && delivery.attempts > 0)
            return (
              <li key={delivery.id}>
                <details className="delivery">
                  <summary>
                    <Badge tone={state.tone}>{state.label}</Badge>
                    <span className="grow">
                      <span>
                        <strong>{eventLabel(delivery.eventType)}</strong>
                        <small className="muted"> · {dateTime(delivery.createdAt)}</small>
                      </span>
                      <span className="delivery-detail">{state.detail}</span>
                    </span>
                  </summary>
                  <div className="delivery-body stack">
                    <small className="muted">
                      Id <code>{delivery.eventId}</code>
                    </small>
                    <pre className="integrations-code">{prettyPayload(delivery.payload)}</pre>
                    {retriable && (
                      <div className="actions">
                        <button
                          type="button"
                          className="secondary sm"
                          disabled={!webhook.active || retry.isPending}
                          title={webhook.active ? undefined : tr('Enciende el webhook para reenviar', 'Turn the webhook on to resend')}
                          onClick={() => retry.mutate(delivery)}
                        >
                          {retry.isPending && retry.variables?.id === delivery.id ? <ButtonSpinner /> : <RefreshCw />}
                          {tr('Reenviar ahora', 'Resend now')}
                        </button>
                      </div>
                    )}
                  </div>
                </details>
              </li>
            )
          })}
        </ul>
      )}
    </Drawer>
  )
}
