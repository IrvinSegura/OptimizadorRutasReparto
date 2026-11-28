import { describe, expect, it } from 'vitest'
import { composeSalesDay, lastQuantities, toBase, type SalesDay, type SalesVisit } from './sales'

function visit(id: string): SalesVisit {
  return {
    id,
    sequence: 1,
    arrivesAt: '09:00:00',
    departsAt: '09:10:00',
    status: 'PENDING',
    noOrderReason: null,
    orderId: null,
    deliveryDate: null,
    locationId: `l-${id}`,
    customerId: `c-${id}`,
    customerCode: null,
    customerName: 'Abarrotes',
    label: null,
    address: null,
    point: null,
    phone: null,
    expected: [12_000],
    confidence: 'HIGH',
  }
}

const day: SalesDay = {
  date: '2026-11-16',
  deliveryDate: '2026-11-17',
  dimensions: ['WEIGHT'],
  units: ['g'],
  route: {
    id: 'r',
    repId: 'rep',
    repName: 'Ana',
    leavesAt: '08:00:00',
    returnsAt: '15:00:00',
    distanceMeters: 12_000,
    visits: [visit('a'), visit('b')],
  },
}

describe('sales day on the phone', () => {
  it('shows what is still waiting to be sent on top of what the server knows', () => {
    const shown = composeSalesDay(day, [
      { id: '1', visitId: 'a', type: 'ORDER', quantities: [5000] },
      { id: '2', visitId: 'b', type: 'NO_ORDER', reason: 'Estaba cerrado' },
    ])

    expect(shown.route!.visits.map((item) => item.status)).toEqual(['ORDERED', 'NO_ORDER'])
    expect(shown.route!.visits[1].noOrderReason).toBe('Estaba cerrado')
  })

  it('takes the latest of several entries for the same visit', () => {
    const shown = composeSalesDay(day, [
      { id: '1', visitId: 'a', type: 'NO_ORDER', reason: 'Tiene inventario' },
      { id: '2', visitId: 'a', type: 'ORDER', quantities: [5000] },
    ])

    expect(shown.route!.visits[0].status).toBe('ORDERED')
  })

  it('starts an edit from the last order entered, not from a later "no order"', () => {
    const order = { id: '1', visitId: 'a', type: 'ORDER' as const, quantities: [5000] }

    expect(lastQuantities('a', [order])).toEqual([5000])
    expect(lastQuantities('a', [order, { id: '2', visitId: 'a', type: 'NO_ORDER' }])).toBeNull()
    expect(lastQuantities('b', [order])).toBeNull()
  })

  it('turns what the rep types into base units', () => {
    expect(toBase(3.5, 1000)).toBe(3500)
    expect(toBase(-1, 1000)).toBe(0)
  })
})
