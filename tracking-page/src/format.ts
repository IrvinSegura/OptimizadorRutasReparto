import { clockTime, money as sharedMoney, quantity as sharedQuantity } from '@shared'
import type { Dimension, PublicReceipt, PublicStopView, RequestKind, StopStatus, TimeWindow } from './api'

/** "$1,250.00" */
export function money(cents: number, currency: string): string {
  return sharedMoney(cents, currency)
}

/** "12 cajas", "150 kg": from the base units the API sends. */
export function quantity(dimension: Dimension, value: number): string {
  return sharedQuantity(dimension, value, 1)
}

export const PAYMENT: Record<NonNullable<PublicReceipt['paymentMethod']>, string> = {
  CASH: 'Efectivo',
  TRANSFER: 'Transferencia',
  CARD: 'Tarjeta',
  CREDIT: 'A crédito',
}

export const OUTCOME = {
  DELIVERED: 'Entregado',
  PARTIALLY_DELIVERED: 'Entrega parcial',
  REJECTED: 'Rechazado',
} as const

/** "12 nov 2026, 10:52" in the organization's time zone. */
export function dateTime(iso: string, timeZone: string): string {
  return new Date(iso).toLocaleString('es-MX', {
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
    timeZone,
  })
}

/** "10:45" in the organization's time zone. */
export function time(iso: string | null | undefined, timeZone: string): string {
  return clockTime(iso, timeZone)
}

/** "09:00 a 13:00 y 16:00 a 18:00", or "Todo el día". */
export function windows(list: TimeWindow[]): string {
  if (list.length === 0) {
    return 'Todo el día'
  }
  return list.map((window) => `${window.opens.slice(0, 5)} a ${window.closes.slice(0, 5)}`).join(' y ')
}

/** How long ago a position was taken, in words. */
export function ago(iso: string, now = Date.now()): string {
  const minutes = Math.round((now - new Date(iso).getTime()) / 60_000)
  return minutes < 1 ? 'hace un momento' : minutes === 1 ? 'hace 1 minuto' : `hace ${minutes} minutos`
}

export type Phase = 'preparing' | 'onTheWay' | 'next' | 'arrived' | 'delivered' | 'failed' | 'cancelled'

/** Where the delivery is, as the customer understands it. */
export function phaseOf(stop: PublicStopView): Phase {
  switch (stop.status) {
    case 'DELIVERED':
    case 'PARTIALLY_DELIVERED':
      return 'delivered'
    case 'FAILED':
      return 'failed'
    // The office took the delivery off the route: the truck is not coming, whatever the route does
    case 'CANCELLED':
      return 'cancelled'
    case 'ARRIVED':
      return 'arrived'
    default:
      if (stop.routeStatus !== 'STARTED') {
        return 'preparing'
      }
      return stop.next ? 'next' : 'onTheWay'
  }
}

/** The four steps of the progress bar; failed and cancelled deliveries end on the last one. */
export const STEPS: { phase: Phase; label: string }[] = [
  { phase: 'preparing', label: 'Preparando' },
  { phase: 'onTheWay', label: 'En camino' },
  { phase: 'next', label: 'Eres el siguiente' },
  { phase: 'delivered', label: 'Entregado' },
]

export function stepIndex(phase: Phase): number {
  switch (phase) {
    case 'preparing':
      return 0
    case 'onTheWay':
      return 1
    case 'next':
    case 'arrived':
      return 2
    case 'delivered':
    case 'failed':
    case 'cancelled':
      return 3
  }
}

// Why the driver could not deliver, as the customer reads it after "No pudimos entregar porque…"
const FAILURE_REASONS: Record<string, string> = {
  CUSTOMER_CLOSED: 'el negocio estaba cerrado',
  CUSTOMER_ABSENT: 'no había quien recibiera',
  ORDER_REJECTED: 'se rechazó el pedido',
  NO_PAYMENT: 'no se pudo cobrar',
  WRONG_ADDRESS: 'no encontramos la dirección',
  NO_ACCESS: 'no hubo acceso al lugar',
  OUT_OF_TIME: 'llegamos fuera de tu horario',
  VEHICLE_PROBLEM: 'el camión tuvo un problema',
  OTHER: 'hubo un imprevisto en la ruta',
}

export function failureText(code: string | null): string | null {
  return code ? (FAILURE_REASONS[code] ?? FAILURE_REASONS.OTHER) : null
}

/** An estimate that already passed means the truck can show up any moment, not that it arrives at a past hour. */
export function isPast(iso: string | null | undefined, now = Date.now()): boolean {
  return !!iso && new Date(iso).getTime() < now
}

/** Today's ISO date where the organization is. */
export function todayIn(timeZone: string, now = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone, year: 'numeric', month: '2-digit', day: '2-digit' }).format(now)
}

/** The first day the customer can ask for: after the delivery's day, and never today or earlier. */
export function firstOtherDay(serviceDate: string, today: string): string {
  const afterService = addDays(serviceDate, 1)
  const tomorrow = addDays(today, 1)
  return afterService > tomorrow ? afterService : tomorrow
}

export const REQUEST: Record<RequestKind, string> = {
  NOT_AVAILABLE: 'No habrá quien reciba',
  RESCHEDULE: 'Pidió otro día',
  INSTRUCTIONS: 'Indicaciones para el repartidor',
  PROBLEM: 'Problema con la entrega',
}

export const STATUS: Record<StopStatus, string> = {
  PENDING: 'Por entregar',
  ARRIVED: 'El repartidor llegó',
  SKIPPED: 'Por entregar',
  DELIVERED: 'Entregado',
  PARTIALLY_DELIVERED: 'Entrega parcial',
  FAILED: 'No entregado',
  CANCELLED: 'Cancelada',
}

// What the API answers, in the customer's words; anything else falls back to a generic message
const ERRORS: Record<string, string> = {
  INVALID_CUSTOMER_REQUEST: 'Revisa lo que escribiste: falta el mensaje o la fecha no es válida.',
  REQUEST_NOT_OPEN: 'La entrega ya avanzó y ya no se puede cambiar. Llama a la oficina si necesitas algo.',
  TOO_MANY_REQUESTS: 'Ya enviaste varios mensajes para esta entrega. Mejor llama a la oficina.',
  RATING_NOT_OPEN: 'Podrás calificar cuando se entregue el pedido.',
  ALREADY_RATED: 'Esta entrega ya fue calificada.',
  TRACKING_LINK_NOT_FOUND: 'Este enlace ya venció.',
  STORE_LINK_NOT_FOUND: 'Este enlace ya venció.',
  AUTO_ORDER_CLOSED: 'Ya pasó la hora para responder. Llama a la oficina si necesitas cambiar algo.',
  AUTO_ORDER_IN_PREPARATION: 'Tu pedido ya se está preparando. Llama a la oficina para cambiarlo.',
  ORDER_STATE: 'Tu pedido ya se está preparando. Llama a la oficina para cambiarlo.',
  INVALID_AUTO_ORDER: 'Revisa las cantidades: al menos una debe ser mayor que cero.',
  AUTO_ORDER_TOO_LARGE: 'Es mucho más de lo de costumbre. Llama a la oficina para un pedido así de grande.',
  AUTO_ORDER_NOT_FOUND: 'Este pedido sugerido ya no está disponible.',
}

export function errorText(code: string | null): string {
  return (code && ERRORS[code]) || 'No se pudo enviar. Revisa tu conexión e intenta de nuevo.'
}

/** "jueves 12 de noviembre", from an ISO date. */
export function day(isoDate: string): string {
  const [year, month, date] = isoDate.split('-').map(Number)
  return new Date(Date.UTC(year, month - 1, date)).toLocaleDateString('es-MX', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    timeZone: 'UTC',
  })
}

/** The ISO date that many days after another. */
export function addDays(isoDate: string, days: number): string {
  const [year, month, date] = isoDate.split('-').map(Number)
  return new Date(Date.UTC(year, month - 1, date + days)).toISOString().slice(0, 10)
}

/** tel: link, digits and the leading + only. */
export function telUrl(phone: string): string {
  return `tel:${phone.replace(/[^\d+]/g, '')}`
}

/**
 * WhatsApp's link needs the number with its country code. The organizations are in Mexico, so a 10-digit number
 * without one gets 52.
 */
export function whatsAppUrl(phone: string, text: string): string {
  const digits = phone.replace(/\D/g, '')
  const international = !phone.trim().startsWith('+') && digits.length === 10 ? `52${digits}` : digits
  return `https://wa.me/${international}?text=${encodeURIComponent(text)}`
}
