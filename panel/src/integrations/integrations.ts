import type { Tone } from '../components/ui'
import type { ApiScope, DeliveryView, WebhookEvent } from '../api/types'
import { dateTime, timeOfDay } from '../lib/format'
import { tr } from '../lib/i18n'

export const SCOPES: Record<ApiScope, { label: string; hint: string }> = {
  'orders:read': {
    label: tr('Leer pedidos', 'Read orders'),
    hint: tr('Consultar pedidos y su estado', 'Look up orders and their status'),
  },
  'orders:write': {
    label: tr('Crear y cambiar pedidos', 'Create and change orders'),
    hint: tr('Dar de alta, editar, cancelar e importar pedidos', 'Add, edit, cancel and import orders'),
  },
  'routes:read': {
    label: tr('Leer rutas', 'Read routes'),
    hint: tr('Consultar las rutas publicadas y sus paradas', 'Look up published routes and their stops'),
  },
}

export const EVENTS: Record<WebhookEvent, { label: string; hint: string }> = {
  'order.delivered': {
    label: tr('Pedido entregado', 'Order delivered'),
    hint: tr('Con quién lo recibió y la hora', 'Who received it and when'),
  },
  'order.failed': {
    label: tr('Pedido no entregado', 'Order not delivered'),
    hint: tr('Con el motivo que marcó el chofer', 'With the reason the driver chose'),
  },
  'route.started': {
    label: tr('Ruta en camino', 'Route on its way'),
    hint: tr('Cuando el chofer sale del almacén', 'When the driver leaves the depot'),
  },
  'route.completed': {
    label: tr('Ruta terminada', 'Route finished'),
    hint: tr('Con cuántas paradas se entregaron', 'With how many stops were delivered'),
  },
  'stop.running_late': {
    label: tr('Parada con retraso', 'Stop running late'),
    hint: tr('Cuando el camión ya no llega a tiempo', 'When the truck will no longer make it on time'),
  },
}

export const EVENT_ORDER = Object.keys(EVENTS) as WebhookEvent[]
export const SCOPE_ORDER = Object.keys(SCOPES) as ApiScope[]

export function eventLabel(type: DeliveryView['eventType']): string {
  return type === 'ping' ? tr('Prueba', 'Test') : EVENTS[type].label
}

/** The sender's reasons, which the API writes in English, as the panel shows them. */
export function errorLabel(error: string | null): string | null {
  if (!error) {
    return null
  }
  const answered = /^Answered (\d{3})$/.exec(error)
  if (answered) {
    return tr(`Respondió ${answered[1]}`, `Answered ${answered[1]}`)
  }
  const timeout = /^No answer in (\d+) s$/.exec(error)
  if (timeout) {
    return tr(`No respondió en ${timeout[1]} s`, `No answer in ${timeout[1]} s`)
  }
  if (error.startsWith('Could not connect')) {
    return tr('No se pudo conectar', 'Could not connect')
  }
  if (error.startsWith('Unknown host')) {
    return tr('El dominio no existe', 'The domain does not exist')
  }
  if (error.startsWith('The host is in a private network')) {
    return tr('La dirección es de una red privada; los webhooks no llegan ahí', 'The address is on a private network; webhooks do not reach it')
  }
  return error
}

/** How one delivery went, as a badge and a line under it. */
export function deliveryState(delivery: DeliveryView): {
  tone: Tone
  label: string
  detail: string
} {
  const error = errorLabel(delivery.lastError)
  switch (delivery.status) {
    case 'SUCCEEDED':
      return {
        tone: 'success',
        label: tr('Entregado', 'Delivered'),
        detail: tr(
          `Respondió ${delivery.responseStatus ?? 'bien'} · ${dateTime(delivery.deliveredAt)}${
            delivery.attempts > 1 ? ` · al intento ${delivery.attempts}` : ''
          }`,
          `Answered ${delivery.responseStatus ?? 'OK'} · ${dateTime(delivery.deliveredAt)}${
            delivery.attempts > 1 ? ` · on attempt ${delivery.attempts}` : ''
          }`,
        ),
      }
    case 'FAILED':
      return {
        tone: 'danger',
        label: tr('Falló', 'Failed'),
        detail: [error, delivery.attempts > 0 ? tr(`${delivery.attempts} intento(s)`, `${delivery.attempts} attempt(s)`) : null]
          .filter(Boolean)
          .join(' · '),
      }
    default:
      return delivery.attempts === 0
        ? { tone: 'info', label: tr('En cola', 'Queued'), detail: tr('Sale en unos segundos', 'Goes out in a few seconds') }
        : {
            tone: 'warning',
            label: tr('Reintentando', 'Retrying'),
            detail: [
              error,
              tr(
                `intento ${delivery.attempts + 1} a las ${timeOfDay(delivery.nextAttemptAt)}`,
                `attempt ${delivery.attempts + 1} at ${timeOfDay(delivery.nextAttemptAt)}`,
              ),
            ]
              .filter(Boolean)
              .join(' · '),
          }
  }
}

/** The JSON that was sent, indented for reading; as it came when it is not JSON. */
export function prettyPayload(payload: string): string {
  try {
    return JSON.stringify(JSON.parse(payload), null, 2)
  } catch {
    return payload
  }
}

/** A URL the API takes: https, a host, no user or password, no fragment. Null when it looks fine. */
export function urlProblem(value: string, allowHttp: boolean): string | null {
  const text = value.trim()
  if (!text) {
    return tr('Escribe la dirección que recibirá los avisos.', 'Enter the address that will receive the notifications.')
  }
  let url: URL
  try {
    url = new URL(text)
  } catch {
    return tr('No es una dirección completa; empieza con https://', 'It is not a full address; start with https://')
  }
  if (url.protocol !== 'https:' && !(allowHttp && url.protocol === 'http:')) {
    return tr('Debe empezar con https://', 'It must start with https://')
  }
  if (url.username || url.password) {
    return tr('Sin usuario ni contraseña en la dirección; valida la firma en su lugar.', 'No user or password in the address; check the signature instead.')
  }
  if (url.hash) {
    return tr('Quita lo que va después de #', 'Remove what comes after #')
  }
  return null
}
