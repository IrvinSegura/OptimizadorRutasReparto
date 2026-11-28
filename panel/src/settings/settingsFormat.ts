import type { OrganizationView } from '../api/types'
import { longDate } from '../lib/format'

export const ZONES = [
  'America/Mexico_City',
  'America/Monterrey',
  'America/Merida',
  'America/Cancun',
  'America/Chihuahua',
  'America/Ciudad_Juarez',
  'America/Mazatlan',
  'America/Hermosillo',
  'America/Tijuana',
]

/** "11 de noviembre de 2026": the day the company was created, without the weekday. */
export function createdOn(current: OrganizationView): string {
  return longDate(current.createdAt.slice(0, 10)).replace(/^[^,]+, /, '')
}

export function zoneName(zone: string): string {
  return zone.replace('America/', '').replaceAll('_', ' ')
}

export const pesos = (cents: number) => String(cents / 100)
export const cents = (text: string) => Math.round(Number(text.replace(',', '.')) * 100)
