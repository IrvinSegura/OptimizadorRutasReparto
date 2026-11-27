import { describe, expect, it } from 'vitest'
import type { RedistributionReceiver } from '../api/types'
import { headline } from './RedistributeDialog'

const receiver = (stops: number): RedistributionReceiver => ({
  routeId: `r-${stops}`,
  vehicleName: 'Camión',
  driverName: null,
  routeStatus: 'STARTED',
  received: Array.from({ length: stops }, (_, i) => ({
    stopId: `s-${i}`,
    customerName: 'Tienda',
    position: i + 1,
    arrival: '2026-11-13T18:00:00Z',
  })),
  returnsBefore: '2026-11-13T20:00:00Z',
  returnsAfter: '2026-11-13T20:30:00Z',
  addedMeters: 4000,
  order: [],
})

describe('headline', () => {
  it('says how many stops find a place and on how many routes', () => {
    expect(headline({ pending: 5, receivers: [receiver(2), receiver(1)] })).toBe('3 de 5 paradas tienen lugar en 2 rutas.')
    expect(headline({ pending: 3, receivers: [receiver(3)] })).toBe('Las 3 paradas pendientes tienen lugar en otra ruta.')
    expect(headline({ pending: 1, receivers: [receiver(1)] })).toBe('Su parada pendiente tiene lugar en otra ruta.')
    expect(headline({ pending: 16, receivers: [receiver(1)] })).toBe('1 de 16 paradas tiene lugar en otra ruta.')
  })

  it('says when nothing fits or nothing is left', () => {
    expect(headline({ pending: 4, receivers: [] })).toBe(
      'Ninguna de sus 4 paradas pendientes cabe en otra ruta sin romper una regla.',
    )
    expect(headline({ pending: 0, receivers: [] })).toBe('No le quedan paradas pendientes por repartir.')
  })
})
