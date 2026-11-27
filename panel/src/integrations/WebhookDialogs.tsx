import { useMutation } from '@tanstack/react-query'
import { Check, RotateCw, Trash2, Webhook } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { integrations } from '../api/endpoints'
import type { WebhookEvent, WebhookView } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field, Modal } from '../components/ui'
import { tr } from '../lib/i18n'
import { EVENT_ORDER, EVENTS, urlProblem } from './integrations'
import { SecretShown } from './SecretShown'

/** Local development servers listen on http; everywhere else the API asks for https. */
const ALLOW_HTTP = import.meta.env.DEV

export function WebhookDialog({
  webhook,
  onClose,
  onSaved,
}: {
  webhook: WebhookView | null
  onClose: () => void
  onSaved: () => void
}) {
  const toast = useToast()
  const [url, setUrl] = useState(webhook?.url ?? '')
  const [description, setDescription] = useState(webhook?.description ?? '')
  const [events, setEvents] = useState<WebhookEvent[]>(webhook?.events ?? ['order.delivered', 'order.failed'])
  const [active, setActive] = useState(webhook?.active ?? true)
  const [touched, setTouched] = useState(false)
  const problem = urlProblem(url, ALLOW_HTTP)
  const body = () => ({
    url: url.trim(),
    description: description.trim() || null,
    events,
    active,
  })
  const create = useMutation({
    mutationFn: () => integrations.createWebhook(body()),
    onSuccess: onSaved,
  })
  const update = useMutation({
    mutationFn: () => integrations.updateWebhook(webhook!.id, body()),
    onSuccess: () => {
      toast.success(
        tr('Webhook guardado', 'Webhook saved'),
        active ? undefined : tr('Está apagado: lo que tenía pendiente ya no se manda.', 'It is off: whatever was pending is no longer sent.'),
      )
      onSaved()
      onClose()
    },
  })
  const saving = create.isPending || update.isPending

  const submit = (event: FormEvent) => {
    event.preventDefault()
    setTouched(true)
    if (problem || events.length === 0) {
      return
    }
    if (webhook) {
      update.mutate()
    } else {
      create.mutate()
    }
  }

  if (create.data) {
    return (
      <Modal title={tr('Webhook agregado', 'Webhook added')} icon={Webhook} onClose={onClose}>
        <SecretShown
          label={tr('Secreto de firma', 'Signing secret')}
          value={create.data.secret}
          note={tr(
            'Guárdalo en tu sistema para validar la firma de cada aviso. Solo se muestra esta vez; si lo pierdes, genera uno nuevo.',
            'Store it in your system to check the signature of each notification. It is shown only this once; if you lose it, generate a new one.',
          )}
          onClose={onClose}
        />
      </Modal>
    )
  }

  return (
    <Modal
      title={webhook ? tr('Editar webhook', 'Edit webhook') : tr('Agregar webhook', 'Add webhook')}
      description={tr('La dirección de tu sistema que recibirá los avisos.', 'The address of your system that will receive the notifications.')}
      icon={Webhook}
      onClose={onClose}
    >
      <form className="stack" onSubmit={submit} noValidate>
        <Field
          label={tr('Dirección (URL)', 'Address (URL)')}
          error={touched && problem ? problem : undefined}
          hint={tr('Ejemplo: https://mi-erp.com/avisos/rutas', 'Example: https://my-erp.com/notifications/routes')}
        >
          <input
            type="url"
            autoFocus
            required
            maxLength={500}
            inputMode="url"
            placeholder="https://"
            value={url}
            onChange={(event) => setUrl(event.target.value)}
            onBlur={() => setTouched(true)}
          />
        </Field>
        <Field
          label={tr('Descripción (opcional)', 'Description (optional)')}
          hint={tr('Para reconocerlo: «ERP de facturación», «Shopify»…', 'To recognize it: “Billing ERP”, “Shopify”…')}
        >
          <input maxLength={120} value={description} onChange={(event) => setDescription(event.target.value)} />
        </Field>
        <fieldset className="checks event-checks">
          <legend>{tr('Avisos que recibe', 'Notifications it receives')}</legend>
          {EVENT_ORDER.map((event) => (
            <label key={event} className="check">
              <input
                type="checkbox"
                checked={events.includes(event)}
                onChange={(change) =>
                  setEvents(change.target.checked ? [...events, event] : events.filter((value) => value !== event))
                }
              />
              <span>
                {EVENTS[event].label}
                <small className="muted">{EVENTS[event].hint}</small>
              </span>
            </label>
          ))}
        </fieldset>
        {touched && events.length === 0 && <p className="field-error">{tr('Elige al menos un aviso.', 'Choose at least one notification.')}</p>}
        {webhook && (
          <label className="check">
            <input type="checkbox" checked={active} onChange={(event) => setActive(event.target.checked)} />
            {tr('Activo', 'Active')}
            <small className="muted">
              {tr('— apagado no recibe nada y cancela lo que tenía pendiente', '— when off it receives nothing and cancels whatever was pending')}
            </small>
          </label>
        )}
        <ErrorMessage error={create.error ?? update.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={saving}>
            {saving ? <ButtonSpinner /> : <Check />}
            {webhook ? tr('Guardar', 'Save') : tr('Agregar', 'Add')}
          </button>
        </div>
      </form>
    </Modal>
  )
}

export function RotateDialog({ webhook, onClose }: { webhook: WebhookView; onClose: () => void }) {
  const rotate = useMutation({
    mutationFn: () => integrations.rotateSecret(webhook.id),
  })
  return (
    <Modal title={tr('Nuevo secreto de firma', 'New signing secret')} icon={RotateCw} tone="warning" onClose={onClose}>
      {rotate.data ? (
        <SecretShown
          label={tr('Secreto nuevo', 'New secret')}
          value={rotate.data.secret}
          note={tr(
            'Los avisos ya se firman con este. Cámbialo en tu sistema ahora; solo se muestra esta vez.',
            'Notifications are now signed with this one. Change it in your system now; it is shown only this once.',
          )}
          onClose={onClose}
        />
      ) : (
        <div className="stack">
          <p>
            {tr('Los avisos de', 'Notifications to')} <code>{webhook.url}</code>{' '}
            {tr(
              'se firmarán con un secreto nuevo desde este momento, y el actual deja de servir. Hazlo si crees que alguien más lo conoce.',
              'will be signed with a new secret from now on, and the current one stops working. Do it if you think someone else knows it.',
            )}
          </p>
          <ErrorMessage error={rotate.error} />
          <div className="actions">
            <button type="button" className="secondary" onClick={onClose}>
              {tr('Cancelar', 'Cancel')}
            </button>
            <button type="button" disabled={rotate.isPending} onClick={() => rotate.mutate()}>
              {rotate.isPending ? <ButtonSpinner /> : <RotateCw />}
              {tr('Generar secreto', 'Generate secret')}
            </button>
          </div>
        </div>
      )}
    </Modal>
  )
}

export function DeleteWebhookDialog({
  webhook,
  onClose,
  onDeleted,
}: {
  webhook: WebhookView
  onClose: () => void
  onDeleted: () => void
}) {
  const toast = useToast()
  const remove = useMutation({
    mutationFn: () => integrations.deleteWebhook(webhook.id),
    onSuccess: () => {
      toast.success(tr('Webhook eliminado', 'Webhook deleted'))
      onDeleted()
    },
  })
  return (
    <Modal title={tr('¿Eliminar este webhook?', 'Delete this webhook?')} icon={Trash2} tone="danger" onClose={onClose}>
      <div className="stack">
        <p>
          <code>{webhook.url}</code>{' '}
          {tr(
            'deja de recibir avisos y se borra su historial. Si solo quieres pausarlo, edítalo y apágalo.',
            'stops receiving notifications and its history is deleted. If you only want to pause it, edit it and turn it off.',
          )}
        </p>
        <ErrorMessage error={remove.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="button" className="danger" disabled={remove.isPending} onClick={() => remove.mutate()}>
            {remove.isPending ? <ButtonSpinner /> : <Trash2 />}
            {tr('Eliminar', 'Delete')}
          </button>
        </div>
      </div>
    </Modal>
  )
}
