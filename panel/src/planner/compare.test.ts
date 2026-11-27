import { describe, expect, it } from 'vitest'
import type { Kpis } from '../api/types'
import { compareScenarios, deltaTone, METRICS, wins } from './compare'

function kpis(overrides: Partial<Kpis>): Kpis {
  return {
    vehiclesUsed: 3,
    vehiclesAvailable: 4,
    assignedOrders: 40,
    unassignedOrders: 0,
    distanceMeters: 120_000,
    driveSeconds: 14_400,
    workSeconds: 25_200,
    waitSeconds: 600,
    lateStops: 0,
    costCents: 500_000,
    co2Grams: 90_000,
    ...overrides,
  }
}

describe('compareScenarios', () => {
  it('marks the best value of each metric and how far the others are from the first', () => {
    const rows = compareScenarios([
      { kpis: kpis({}) },
      { kpis: kpis({ vehiclesUsed: 2, distanceMeters: 135_000, costCents: 450_000 }) },
    ])
    const byKey = Object.fromEntries(rows.map((row) => [row.metric.key, row]))
    expect(byKey.vehiclesUsed.best).toEqual([1])
    expect(byKey.distanceMeters.best).toEqual([0])
    expect(byKey.distanceMeters.deltas).toEqual([null, 15_000])
    expect(byKey.costCents.deltas).toEqual([null, -50_000])
    // Same everywhere: nobody wins it
    expect(byKey.lateStops.best).toEqual([])
  })

  it('leaves out a scenario that was never optimized', () => {
    const rows = compareScenarios([{ kpis: null }, { kpis: kpis({}) }, { kpis: kpis({ assignedOrders: 42 }) }])
    const assigned = rows.find((row) => row.metric.key === 'assignedOrders')!
    expect(assigned.values).toEqual([null, 40, 42])
    expect(assigned.best).toEqual([2])
    expect(assigned.deltas).toEqual([null, null, null])
  })

  it('counts the metrics each scenario is best at', () => {
    const rows = compareScenarios([{ kpis: kpis({}) }, { kpis: kpis({ vehiclesUsed: 2, costCents: 400_000 }) }])
    expect(wins(rows, 2)).toEqual([0, 2])
  })

  it('reads a change as better or worse depending on the metric', () => {
    const distance = METRICS.find((metric) => metric.key === 'distanceMeters')!
    const assigned = METRICS.find((metric) => metric.key === 'assignedOrders')!
    expect(deltaTone(distance, -500)).toBe('better')
    expect(deltaTone(assigned, -1)).toBe('worse')
    expect(deltaTone(assigned, 0)).toBe('same')
  })
})
