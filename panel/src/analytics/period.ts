import { addDays, today } from '../lib/format'
import { locale, tr } from '../lib/i18n'

/** The longest period the API answers, in days (both ends included). */
export const MAX_DAYS = 93

export interface Period {
  from: string
  to: string
}

export type PresetId = '7d' | '30d' | 'month' | 'last-month'

export const PRESETS: { id: PresetId; label: string }[] = [
  { id: '7d', label: tr('7 días', '7 days') },
  { id: '30d', label: tr('30 días', '30 days') },
  { id: 'month', label: tr('Este mes', 'This month') },
  { id: 'last-month', label: tr('Mes pasado', 'Last month') },
]

export function preset(id: PresetId, day = today()): Period {
  const [year, month] = day.split('-').map(Number)
  const first = `${year}-${String(month).padStart(2, '0')}-01`
  switch (id) {
    case '7d':
      return { from: addDays(day, -6), to: day }
    case '30d':
      return { from: addDays(day, -29), to: day }
    case 'month':
      return { from: first, to: day }
    case 'last-month': {
      const lastDay = addDays(first, -1)
      return { from: `${lastDay.slice(0, 7)}-01`, to: lastDay }
    }
  }
}

/** Which preset a period is, if any. */
export function presetOf(period: Period, day = today()): PresetId | null {
  return PRESETS.find((candidate) => {
    const range = preset(candidate.id, day)
    return range.from === period.from && range.to === period.to
  })?.id ?? null
}

export function daysIn(period: Period): number {
  const [fy, fm, fd] = period.from.split('-').map(Number)
  const [ty, tm, td] = period.to.split('-').map(Number)
  return Math.round((Date.UTC(ty, tm - 1, td) - Date.UTC(fy, fm - 1, fd)) / 86_400_000) + 1
}

/**
 * The period in the address bar, or the last 7 days when it is missing or not one the API takes. The end never
 * comes before the start and the span never passes {@link MAX_DAYS}.
 */
export function periodFrom(params: URLSearchParams, day = today()): Period {
  const iso = /^\d{4}-\d{2}-\d{2}$/
  const from = params.get('desde')
  const to = params.get('hasta')
  if (!from || !to || !iso.test(from) || !iso.test(to)) {
    return preset('7d', day)
  }
  const period = from <= to ? { from, to } : { from: to, to: from }
  return daysIn(period) > MAX_DAYS ? { from: addDays(period.to, -(MAX_DAYS - 1)), to: period.to } : period
}

/** 0.873 → "87 %"; null → "—". */
export function percent(rate: number | null | undefined, digits = 0): string {
  if (rate === null || rate === undefined) {
    return '—'
  }
  return `${(rate * 100).toLocaleString(locale, { maximumFractionDigits: digits, minimumFractionDigits: digits })} %`
}

/** Signed minutes: "+12 min", "−3 min", "a tiempo" within half a minute. */
export function delay(minutes: number | null | undefined): string {
  if (minutes === null || minutes === undefined) {
    return '—'
  }
  const rounded = Math.round(minutes)
  if (rounded === 0) {
    return tr('a tiempo', 'on time')
  }
  return `${rounded > 0 ? '+' : '−'}${Math.abs(rounded).toLocaleString(locale)} min`
}

/** Unsigned minutes: "6 min"; null → "—". */
export function minutes(value: number | null | undefined): string {
  if (value === null || value === undefined) {
    return '—'
  }
  return `${Math.round(value).toLocaleString(locale)} min`
}

export function km(value: number): string {
  return `${value.toLocaleString(locale, { maximumFractionDigits: value < 100 ? 1 : 0 })} km`
}

/** Round, readable ticks from 0 to at least `max`. */
export function niceTicks(max: number, count = 4): number[] {
  if (max <= 0) {
    return [0, 1]
  }
  const rough = max / count
  const magnitude = 10 ** Math.floor(Math.log10(rough))
  const step = [1, 2, 2.5, 5, 10].map((factor) => factor * magnitude).find((candidate) => candidate >= rough) ?? rough
  const ticks: number[] = []
  for (let value = 0; value < max + step * 0.999; value += step) {
    ticks.push(Math.round(value * 1e6) / 1e6)
  }
  return ticks
}
