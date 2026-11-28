import { clockTime, money as sharedMoney, quantity } from '@shared'
import type { CheckItem, FailureReason, IncidentKind, OrderOutcome, PaymentMethod, StopStatus, TimeWindow } from '../api/types'

export function time(iso: string | null | undefined, timeZone: string): string {
  return clockTime(iso, timeZone)
}

/** "Jueves, 12 de noviembre" for a "YYYY-MM-DD" day, whatever the phone's zone. */
export function longDay(date: string): string {
  const text = new Intl.DateTimeFormat('es-MX', { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' }).format(
    new Date(`${date}T12:00:00Z`),
  )
  return text.charAt(0).toUpperCase() + text.slice(1)
}

// Quantities travel in base units (grams, cubic centimeters, pieces); drivers read kilograms and boxes
/** "88 kg · 2 cajas"; empty when there is nothing to carry. */
export function load(values: number[], dimensions: string[]): string {
  return dimensions
    .map((dimension, index) => {
      const value = values[index] ?? 0
      return value > 0 ? quantity(dimension, value) : null
    })
    .filter(Boolean)
    .join(' · ')
}

export function money(cents: number, currency: string): string {
  return sharedMoney(cents, currency)
}

export function windows(list: TimeWindow[]): string {
  return list.length === 0 ? 'Cualquier hora' : list.map((w) => `${w.opens.slice(0, 5)}–${w.closes.slice(0, 5)}`).join(', ')
}

export const STOP_STATUS: Record<StopStatus, string> = {
  PENDING: 'Pendiente',
  ARRIVED: 'En el cliente',
  DELIVERED: 'Entregado',
  PARTIALLY_DELIVERED: 'Entrega parcial',
  FAILED: 'No entregado',
  SKIPPED: 'Para después',
  CANCELLED: 'Cancelado',
}

export const OUTCOMES: Record<OrderOutcome, string> = {
  DELIVERED: 'Completo',
  PARTIALLY_DELIVERED: 'Parcial',
  REJECTED: 'Rechazado',
}

export const PAYMENT_METHODS: Record<PaymentMethod, string> = {
  CASH: 'Efectivo',
  TRANSFER: 'Transferencia',
  CARD: 'Tarjeta',
  CREDIT: 'Crédito',
}

/** The vehicle check before leaving, in the order the driver walks around the truck. */
export const CHECK_ITEMS: Record<CheckItem, string> = {
  TIRES: 'Llantas',
  LIGHTS: 'Luces',
  BRAKES: 'Frenos',
  FLUIDS: 'Aceite y líquidos',
  FUEL: 'Combustible',
  DOCUMENTS: 'Documentos y seguro',
  CARGO_AREA: 'Caja de carga',
}

export const FAILURE_REASONS: Record<FailureReason, string> = {
  CUSTOMER_CLOSED: 'Cerrado',
  CUSTOMER_ABSENT: 'No había quien recibiera',
  ORDER_REJECTED: 'Rechazó el pedido',
  NO_PAYMENT: 'No pagó',
  WRONG_ADDRESS: 'Dirección incorrecta',
  NO_ACCESS: 'Sin acceso',
  OUT_OF_TIME: 'Fuera de horario',
  VEHICLE_PROBLEM: 'Problema con el camión',
  OTHER: 'Otro',
}

export const INCIDENT_KINDS: Record<IncidentKind, string> = {
  VEHICLE_BREAKDOWN: 'Falla del camión',
  ACCIDENT: 'Accidente',
  TRAFFIC: 'Tráfico o bloqueo',
  CUSTOMER_CLOSED: 'Cliente cerrado',
  OTHER: 'Otro',
}

const REJECTION_CODES: Record<string, string> = {
  STOP_REASSIGNED: 'La oficina pasó esta parada a otra ruta',
  STOP_CANCELLED: 'La oficina canceló esta parada',
  ROUTE_NOT_STARTED: 'La ruta no estaba iniciada',
  ROUTE_COMPLETED: 'La ruta ya estaba terminada',
  OPEN_STOPS: 'Quedaban paradas sin cerrar',
  FILE_REJECTED: 'La foto o la firma no se pudo guardar',
  PLAN_WITHDRAWN: 'La oficina retiró el plan de esta ruta',
  FILE_MISSING: 'La foto o la firma ya no estaba en el teléfono',
  INVALID_ACTION: 'El servidor no pudo leer los datos (revisa el kilometraje o los montos)',
}

export function rejection(code: string | null | undefined, message: string | null | undefined): string {
  return (code && REJECTION_CODES[code]) || message || 'El servidor no lo aceptó'
}

export const ACTION_NAMES: Record<string, string> = {
  START_ROUTE: 'Inicio de ruta',
  ARRIVE: 'Llegada',
  DELIVER: 'Entrega',
  FAIL: 'No entrega',
  SKIP: 'Dejar para después',
  REPORT_INCIDENT: 'Incidente',
  CLOSE_CASH: 'Corte de caja',
  COMPLETE_ROUTE: 'Fin de ruta',
  START_BREAK: 'Inicio de pausa',
  END_BREAK: 'Fin de pausa',
  SEE_CHANGES: 'Cambios vistos',
  CHECK_VEHICLE: 'Revisión del vehículo',
}

export type Tone = 'neutral' | 'info' | 'success' | 'warning' | 'danger'

export const STOP_TONE: Record<StopStatus, Tone> = {
  PENDING: 'neutral',
  ARRIVED: 'info',
  DELIVERED: 'success',
  PARTIALLY_DELIVERED: 'warning',
  FAILED: 'danger',
  SKIPPED: 'warning',
  CANCELLED: 'neutral',
}

export const OUTCOME_TONE: Record<OrderOutcome, Tone> = {
  DELIVERED: 'success',
  PARTIALLY_DELIVERED: 'warning',
  REJECTED: 'danger',
}

/**
 * Cents from what the driver typed: "1250", "1250.50", "1,250.50", "1.250,50", "$ 1 250". Null when it is not an
 * amount (letters, a minus sign, more than two decimals), so the form asks again instead of saving $0.
 */
export function parseCents(text: string): number | null {
  const clean = text.replace(/[\s$]/g, '')
  if (!/^\d[\d.,]*$/.test(clean)) {
    return null
  }
  const lastDot = clean.lastIndexOf('.')
  const lastComma = clean.lastIndexOf(',')
  const separator = Math.max(lastDot, lastComma)
  let whole = clean
  let fraction = ''
  // The last separator is the decimal one when one or two digits follow it; otherwise all are thousands
  if (separator >= 0 && clean.length - separator - 1 <= 2 && clean.length - separator - 1 > 0) {
    whole = clean.slice(0, separator)
    fraction = clean.slice(separator + 1)
  }
  whole = whole.replace(/[.,]/g, '')
  if (whole.length === 0 || whole.length > 10) {
    return null
  }
  return Number(whole) * 100 + Number(fraction.padEnd(2, '0'))
}

/** An odometer the server takes: whole kilometers, at most 7 digits. */
export function odometerDigits(text: string): string {
  return text.replace(/\D/g, '').slice(0, 7)
}
