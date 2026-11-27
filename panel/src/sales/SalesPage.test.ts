import { describe, expect, it } from 'vitest'
import { frequencyLabel, slotLabel, slotsLabel } from './SalesPage'
import { share, suggestedRef, why } from '../analytics/DemandSuggestions'
import type { DemandSuggestion } from '../api/types'

describe('visit days', () => {
  it('names a weekly visit by its weekday', () => {
    expect(slotLabel(3, 'WEEKLY')).toBe('Ju')
  })

  it('names the two weeks of a fortnightly visit', () => {
    // Week 1 of the cycle, Monday
    expect(slotLabel(7, 'FORTNIGHTLY')).toBe('Lu, semanas 2 y 4')
  })

  it('names the week of a visit every four weeks', () => {
    expect(slotLabel(15, 'FOUR_WEEKLY')).toBe('Ma, semana 3')
  })

  it('joins several visits and shows a dash for none', () => {
    expect(slotsLabel([0, 3], 'WEEKLY')).toBe('Lu · Ju')
    expect(slotsLabel([], 'WEEKLY')).toBe('—')
  })

  it('says how often', () => {
    expect(frequencyLabel({ frequency: 'WEEKLY', visitsPerWeek: 2 })).toBe('Semanal, 2 veces')
    expect(frequencyLabel({ frequency: 'FOUR_WEEKLY', visitsPerWeek: 1 })).toBe('Cada cuatro semanas')
  })
})

describe('expected orders', () => {
  const base: DemandSuggestion = {
    locationId: '0a1b2c3d-0000-0000-0000-000000000000',
    customerId: 'c',
    customerCode: null,
    customerName: 'Abarrotes',
    label: 'Principal',
    date: '2026-11-16',
    method: 'WEEKDAY',
    confidence: 'HIGH',
    quantities: [1000],
    cadenceWeeks: 1,
    weeksSeen: 8,
    weeksOrdered: 7,
    intervalDays: 0,
    lastOrder: '2026-11-09',
    daysSinceLast: 7,
  }

  it('explains a weekday habit and an interval', () => {
    expect(why(base)).toBe('Pidió 7 de 8 veces este día (cada semana)')
    expect(why({ ...base, method: 'INTERMITTENT', intervalDays: 9.4, daysSinceLast: 9 })).toBe(
      'Pide cada ~9 días; el último hace 9',
    )
  })

  it('gives the same reference to the same place and day', () => {
    expect(suggestedRef(base)).toBe('PR-20261116-0a1b2c3d')
  })

  it('shows shares as whole percents', () => {
    expect(share(0.857)).toBe('86 %')
    expect(share(null)).toBe('—')
  })
})
