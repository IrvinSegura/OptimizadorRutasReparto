// How the three apps write money, clock times and loads. The API sends money in cents and loads in base units
// (grams, cubic centimeters, pieces); people read pesos, kilograms and boxes.

export type Dimension = 'WEIGHT' | 'VOLUME' | 'BOXES' | 'PALLETS' | 'UNITS'

/** "$1,250.00" */
export function money(cents: number, currency: string, locale = 'es-MX'): string {
  return (cents / 100).toLocaleString(locale, { style: 'currency', currency })
}

/** "10:45" in the given time zone, 24-hour; "—" when there is no time. */
export function clockTime(iso: string | null | undefined, timeZone: string, locale = 'es-MX'): string {
  if (!iso) {
    return '—'
  }
  return new Date(iso).toLocaleTimeString(locale, { hour: '2-digit', minute: '2-digit', hour12: false, timeZone })
}

/** How many base units make one of what people read, and its name in singular and plural. */
export const DIMENSION_UNITS: Record<Dimension, { factor: number; one: string; many: string }> = {
  WEIGHT: { factor: 1_000, one: 'kg', many: 'kg' },
  VOLUME: { factor: 1_000_000, one: 'm³', many: 'm³' },
  BOXES: { factor: 1, one: 'caja', many: 'cajas' },
  PALLETS: { factor: 1, one: 'tarima', many: 'tarimas' },
  UNITS: { factor: 1, one: 'pieza', many: 'piezas' },
}

/** "150 kg", "1 caja", "12 cajas" from base units; unknown dimensions keep their own name. */
export function quantity(dimension: string, value: number, digits = 2, locale = 'es-MX'): string {
  const unit = DIMENSION_UNITS[dimension as Dimension] ?? { factor: 1, one: dimension.toLowerCase(), many: dimension.toLowerCase() }
  const amount = value / unit.factor
  return `${amount.toLocaleString(locale, { maximumFractionDigits: digits })} ${amount === 1 ? unit.one : unit.many}`
}
