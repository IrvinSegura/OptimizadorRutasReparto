import { describe, expect, it } from 'vitest'
import { change, minutes } from './ServiceTimeSuggestions'

describe('service time suggestions', () => {
  it('reads minutes with a decimal only when it has one', () => {
    expect(minutes(12)).toBe('12 min')
    expect(minutes(7.5)).toBe('7.5 min')
  })

  it('says the change against what plans use', () => {
    expect(change({ currentMinutes: 10, suggestedMinutes: 20 })).toBe('+10 min')
    expect(change({ currentMinutes: 15, suggestedMinutes: 4 })).toBe('−11 min')
  })
})
