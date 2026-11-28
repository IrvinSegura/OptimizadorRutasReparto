import { describe, expect, it } from 'vitest'
import { hashPin, pinMatches, pinProblem } from './pin'

describe('the PIN', () => {
  it('refuses the PINs anyone would guess first', () => {
    expect(pinProblem('4826')).toBeNull()
    expect(pinProblem('123')).not.toBeNull()
    expect(pinProblem('1111')).not.toBeNull()
    expect(pinProblem('1234')).not.toBeNull()
    expect(pinProblem('9876')).not.toBeNull()
    expect(pinProblem('12a4')).not.toBeNull()
  })

  it('unlocks offline only with the PIN it was saved with', async () => {
    const { hash, salt } = await hashPin('4826')
    expect(await pinMatches('4826', hash, salt)).toBe(true)
    expect(await pinMatches('4827', hash, salt)).toBe(false)
  })
})
