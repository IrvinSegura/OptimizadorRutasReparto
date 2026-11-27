import { DIMENSION_UNITS, money as sharedMoney } from '@shared'
import type { CapacityDimension, DayOfWeek, TimeWindow } from '../api/types'
import { language, locale, tr } from './i18n'
import { DAY_ORDER, DAYS } from './labels'

const LOCALE = locale

/** Seconds since local midnight as "HH:mm"; past midnight shows "+1". */
export function clock(seconds: number): string {
  const day = Math.floor(seconds / 86_400)
  const rest = ((seconds % 86_400) + 86_400) % 86_400
  const hours = Math.floor(rest / 3_600)
  const minutes = Math.floor((rest % 3_600) / 60)
  const text = `${String(hours).padStart(2, '0')}:${String(minutes).padStart(2, '0')}`
  return day > 0 ? `${text} (+${day})` : text
}

/** "07:00:00" or "07:00" as "07:00". */
export function shortTime(time: string | null | undefined): string {
  return time ? time.slice(0, 5) : ''
}

/** "07:30" as seconds since midnight. */
export function secondsOf(time: string): number {
  const [hours, minutes, seconds] = time.split(':').map(Number)
  return hours * 3_600 + minutes * 60 + (seconds || 0)
}

export function duration(seconds: number): string {
  const minutes = Math.round(seconds / 60)
  if (minutes < 60) {
    return `${minutes} min`
  }
  const hours = Math.floor(minutes / 60)
  const rest = minutes % 60
  return rest === 0 ? `${hours} h` : `${hours} h ${rest} min`
}

export function distance(meters: number): string {
  return meters < 1_000
    ? `${Math.round(meters)} m`
    : `${(meters / 1_000).toLocaleString(LOCALE, { maximumFractionDigits: 1 })} km`
}

export function money(cents: number | null | undefined, currency = 'MXN'): string {
  return sharedMoney(cents ?? 0, currency, LOCALE)
}

/** Grams of CO₂ as "850 kg CO₂" or "1.2 t CO₂". */
export function co2(grams: number): string {
  if (grams < 1_000) return `${Math.round(grams)} g CO₂`
  if (grams < 1_000_000) return `${(grams / 1_000).toLocaleString(LOCALE, { maximumFractionDigits: 1 })} kg CO₂`
  return `${(grams / 1_000_000).toLocaleString(LOCALE, { maximumFractionDigits: 2 })} t CO₂`
}

export function integer(value: number): string {
  return value.toLocaleString(LOCALE)
}

/** "2026-11-11" in words, without shifting it to another day by time zone. */
export function longDate(isoDate: string): string {
  const [year, month, day] = isoDate.split('-').map(Number)
  return new Date(year, month - 1, day).toLocaleDateString(LOCALE, {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
  })
}

export function dateTime(iso: string | null | undefined): string {
  return iso ? new Date(iso).toLocaleString(LOCALE, { dateStyle: 'medium', timeStyle: 'short' }) : ''
}

/** Only the time of an instant, "12:51 p.m.": for lists that already belong to one day. */
export function timeOfDay(iso: string | null | undefined): string {
  return iso ? new Date(iso).toLocaleTimeString(LOCALE, { timeStyle: 'short' }) : ''
}

/** "En pausa desde 1:30 p.m." ("On break since 1:30 PM") while the driver is on a break, else null. */
export function breakLabel(route: { onBreakSince: string | null }): string | null {
  return route.onBreakSince
    ? tr(`En pausa desde ${timeOfDay(route.onBreakSince)}`, `On break since ${timeOfDay(route.onBreakSince)}`)
    : null
}

/**
 * Whether the driver read the office's last change to a route on the road: null if there was none or the day is over.
 */
export function changesNotice(route: {
  status: string
  changedAt: string | null
  changesSeenAt: string | null
}): { seen: boolean; text: string; hint: string } | null {
  if (!route.changedAt || route.status === 'COMPLETED') return null
  const seen = route.changesSeenAt !== null && Date.parse(route.changesSeenAt) >= Date.parse(route.changedAt)
  return seen
    ? {
        seen,
        text: tr(`Vio los cambios ${timeOfDay(route.changesSeenAt)}`, `Saw the changes ${timeOfDay(route.changesSeenAt)}`),
        hint: tr(
          `Cambiaste la ruta a las ${timeOfDay(route.changedAt)} y el chofer lo confirmó en su teléfono`,
          `You changed the route at ${timeOfDay(route.changedAt)} and the driver confirmed it on their phone`,
        ),
      }
    : {
        seen,
        text: tr('Cambios sin ver', 'Changes not seen'),
        hint: tr(
          `Cambiaste la ruta a las ${timeOfDay(route.changedAt)} y el chofer aún no lo confirma en su teléfono`,
          `You changed the route at ${timeOfDay(route.changedAt)} and the driver has not confirmed it on their phone yet`,
        ),
      }
}

/** Total break time as "25 min" or "1 h 10 min". */
export function breakTotal(seconds: number): string {
  const minutes = Math.round(seconds / 60)
  return minutes < 60 ? `${minutes} min` : `${Math.floor(minutes / 60)} h ${minutes % 60} min`
}

// The organization's zone once its settings load: a dispatcher travelling, or a browser set to UTC, still plans the
// organization's day
let organizationZone: string | undefined

export function setOrganizationZone(timeZone: string | undefined): void {
  organizationZone = timeZone
}

/** Today in the organization's zone (the browser's until its settings load) as "YYYY-MM-DD". */
export function today(now = new Date()): string {
  if (organizationZone) {
    try {
      return new Intl.DateTimeFormat('en-CA', {
        timeZone: organizationZone,
        year: 'numeric',
        month: '2-digit',
        day: '2-digit',
      }).format(now)
    } catch {
      // An unknown zone: the browser's day
    }
  }
  return isoDateOf(now)
}

export function isoDateOf(date: Date): string {
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${date.getFullYear()}-${month}-${day}`
}

export function addDays(isoDate: string, days: number): string {
  const [year, month, day] = isoDate.split('-').map(Number)
  return isoDateOf(new Date(year, month - 1, day + days))
}

const pad = (value: number) => String(value).padStart(2, '0')

/** "20:30" the way people say it: "8:30 p. m.", or "8:30 PM" in English */
export function timeLabel(time: string): string {
  const [hours, minutes] = time.split(':').map(Number)
  const hour = hours % 12 === 0 ? 12 : hours % 12
  if (language === 'en') {
    return `${hour}:${pad(minutes)} ${hours < 12 ? 'AM' : 'PM'}`
  }
  return `${hour}:${pad(minutes)} ${hours < 12 ? 'a. m.' : 'p. m.'}`
}

/** A typed time of day ("8", "830", "8:30 pm", "20:30") as "HH:MM"; null when it is not one. */
export function parseTime(text: string): string | null {
  const match = /^(\d{1,2})(?::?(\d{2}))?(am|pm|a|p)?$/.exec(text.trim().toLowerCase().replace(/[.\s]/g, ''))
  if (!match) {
    return null
  }
  let hours = Number(match[1])
  const minutes = Number(match[2] ?? 0)
  const half = match[3]?.[0]
  if (half) {
    if (hours < 1 || hours > 12) {
      return null
    }
    hours = (hours % 12) + (half === 'p' ? 12 : 0)
  }
  return hours > 23 || minutes > 59 ? null : `${pad(hours)}:${pad(minutes)}`
}

/** "Vie 13 nov 2026" */
export function shortDate(isoDate: string): string {
  const [year, month, day] = isoDate.split('-').map(Number)
  const date = new Date(year, month - 1, day)
  const part = (options: Intl.DateTimeFormatOptions) => date.toLocaleDateString(LOCALE, options).replace('.', '')
  const weekday = part({ weekday: 'short' })
  return `${weekday.charAt(0).toUpperCase()}${weekday.slice(1)} ${day} ${part({ month: 'short' })} ${year}`
}

/** "Hoy", "Mañana" or "Ayer" (Today, Tomorrow, Yesterday) when the day is one of those. */
export function relativeDay(isoDate: string, todayDate = today()): string | null {
  return isoDate === todayDate
    ? tr('Hoy', 'Today')
    : isoDate === addDays(todayDate, 1)
      ? tr('Mañana', 'Tomorrow')
      : isoDate === addDays(todayDate, -1)
        ? tr('Ayer', 'Yesterday')
        : null
}

/** "2026-11" plus some months. */
export function addMonths(month: string, months: number): string {
  const [year, number] = month.split('-').map(Number)
  return isoDateOf(new Date(year, number - 1 + months, 1)).slice(0, 7)
}

/** "noviembre de 2026" */
export function monthTitle(month: string): string {
  const [year, number] = month.split('-').map(Number)
  return new Date(year, number - 1, 1).toLocaleDateString(LOCALE, { month: 'long', year: 'numeric' })
}

/** The six weeks a month view shows, Monday first, with the neighbors' days that fill them. */
export function monthGrid(month: string): string[] {
  const [year, number] = month.split('-').map(Number)
  const offset = (new Date(year, number - 1, 1).getDay() + 6) % 7
  return Array.from({ length: 42 }, (_, index) => isoDateOf(new Date(year, number - 1, 1 - offset + index)))
}

// Quantities are whole base units (grams, cubic centimeters, pieces); people read kilograms and cubic meters. The
// factors are the other apps' (shared/); the names are the panel's own, in its two languages
const DIMENSIONS: Record<CapacityDimension, { label: string; unit: string; factor: number }> = {
  WEIGHT: { label: tr('Peso', 'Weight'), unit: 'kg', factor: DIMENSION_UNITS.WEIGHT.factor },
  VOLUME: { label: tr('Volumen', 'Volume'), unit: 'm³', factor: DIMENSION_UNITS.VOLUME.factor },
  BOXES: { label: tr('Cajas', 'Boxes'), unit: tr('cajas', 'boxes'), factor: DIMENSION_UNITS.BOXES.factor },
  PALLETS: { label: tr('Tarimas', 'Pallets'), unit: tr('tarimas', 'pallets'), factor: DIMENSION_UNITS.PALLETS.factor },
  UNITS: { label: tr('Piezas', 'Units'), unit: tr('pzas', 'pcs'), factor: DIMENSION_UNITS.UNITS.factor },
}

export function dimensionLabel(dimension: CapacityDimension): string {
  return DIMENSIONS[dimension].label
}

export function dimensionUnit(dimension: CapacityDimension): string {
  return DIMENSIONS[dimension].unit
}

/** A base-unit quantity in the unit people use, e.g. 3500000 g as "3,500 kg". */
export function quantity(value: number, dimension: CapacityDimension): string {
  const { unit, factor } = DIMENSIONS[dimension]
  return `${(value / factor).toLocaleString(LOCALE, { maximumFractionDigits: 2 })} ${unit}`
}

/** What a person types ("3.5" kg) as base units (3500 g). */
export function toBaseUnits(value: number, dimension: CapacityDimension): number {
  return Math.round(value * DIMENSIONS[dimension].factor)
}

export function fromBaseUnits(value: number, dimension: CapacityDimension): number {
  return value / DIMENSIONS[dimension].factor
}

export function quantities(values: number[], dimensions: CapacityDimension[]): string {
  return dimensions
    .map((dimension, index) => quantity(values[index] ?? 0, dimension))
    .join(' · ')
}

function windowsText(list: TimeWindow[] | undefined): string | null {
  return list?.length ? list.map((window) => `${shortTime(window.opens)}–${shortTime(window.closes)}`).join(', ') : null
}

/** "Todos los días · 08:00–12:00", or the days grouped by their hours; none at all means any time. */
export function receivingHours(windows: Partial<Record<DayOfWeek, TimeWindow[]>>): string[] {
  const open = DAY_ORDER.flatMap((day) => {
    const text = windowsText(windows[day])
    return text ? [{ day, text }] : []
  })
  if (open.length === 0) {
    return [tr('A cualquier hora', 'Any time')]
  }
  if (open.length === DAY_ORDER.length && open.every((entry) => entry.text === open[0].text)) {
    return [`${tr('Todos los días', 'Every day')} · ${open[0].text}`]
  }
  const groups = new Map<string, DayOfWeek[]>()
  for (const { day, text } of open) {
    groups.set(text, [...(groups.get(text) ?? []), day])
  }
  return [...groups].map(([text, days]) => `${days.map((day) => DAYS[day].slice(0, 2)).join(' ')} · ${text}`)
}
