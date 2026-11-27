import type { VisitFrequency, VisitPlanView } from '../api/types'
import { DAY_ORDER, DAYS } from '../lib/labels'
import { tr } from '../lib/i18n'

export const FREQUENCIES: Record<VisitFrequency, string> = {
  WEEKLY: tr('Semanal', 'Weekly'),
  FORTNIGHTLY: tr('Cada dos semanas', 'Every two weeks'),
  FOUR_WEEKLY: tr('Cada cuatro semanas', 'Every four weeks'),
}

/** "Semanal, 2 veces", "Cada dos semanas"… */
export function frequencyLabel(plan: Pick<VisitPlanView, 'frequency' | 'visitsPerWeek'>): string {
  if (plan.frequency === 'WEEKLY') {
    return plan.visitsPerWeek === 1
      ? tr('Semanal', 'Weekly')
      : tr(`Semanal, ${plan.visitsPerWeek} veces`, `Weekly, ${plan.visitsPerWeek} times`)
  }
  return FREQUENCIES[plan.frequency]
}

/**
 * A day of the four-week cycle as people say it: "Lu" for a weekly visit, "Lu, semanas 1 y 3" for a fortnightly one,
 * "Lu, semana 2" for one every four weeks.
 */
export function slotLabel(slot: number, frequency: VisitFrequency): string {
  const week = Math.floor(slot / 7)
  const day = DAYS[DAY_ORDER[slot % 7]].slice(0, 2)
  if (frequency === 'WEEKLY') {
    return day
  }
  if (frequency === 'FORTNIGHTLY') {
    return tr(`${day}, semanas ${week + 1} y ${week + 3}`, `${day}, weeks ${week + 1} and ${week + 3}`)
  }
  return tr(`${day}, semana ${week + 1}`, `${day}, week ${week + 1}`)
}

export function slotsLabel(slots: number[], frequency: VisitFrequency): string {
  return slots.length === 0 ? '—' : slots.map((slot) => slotLabel(slot, frequency)).join(' · ')
}
