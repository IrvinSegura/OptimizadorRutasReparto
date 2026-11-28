import { describe, expect, it } from 'vitest'
import { orderOfCode } from './scan'
import type { OrderLine } from '../api/types'

const orders: OrderLine[] = [
  { orderId: 'o1', orderRef: 'PED-1042', outcome: null, reason: null },
  { orderId: 'o2', orderRef: 'PED-1043', outcome: null, reason: null },
  { orderId: 'o3', orderRef: null, outcome: null, reason: null },
]

describe('orderOfCode', () => {
  it('matches the reference however it is written', () => {
    expect(orderOfCode('PED-1042', orders)?.orderId).toBe('o1')
    expect(orderOfCode(' ped1043 ', orders)?.orderId).toBe('o2')
  })

  it('finds the reference inside a longer label code', () => {
    expect(orderOfCode('0001PED10420007', orders)?.orderId).toBe('o1')
  })

  it('tells when the package is not for this stop', () => {
    expect(orderOfCode('PED-2000', orders)).toBeNull()
    expect(orderOfCode('', orders)).toBeNull()
  })
})
