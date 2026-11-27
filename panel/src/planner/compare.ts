import type { Kpis, ScenarioSummary } from '../api/types'
import { tr } from '../lib/i18n'

/** Which way a number gets better. */
type Better = 'lower' | 'higher'

export interface Metric {
  key: keyof Kpis
  label: string
  better: Better
  kind: 'count' | 'meters' | 'seconds' | 'cents' | 'grams'
}

export const METRICS: Metric[] = [
  { key: 'assignedOrders', label: tr('Pedidos en ruta', 'Orders on routes'), better: 'higher', kind: 'count' },
  { key: 'unassignedOrders', label: tr('Pedidos sin asignar', 'Unassigned orders'), better: 'lower', kind: 'count' },
  { key: 'vehiclesUsed', label: tr('Vehículos que salen', 'Vehicles going out'), better: 'lower', kind: 'count' },
  { key: 'distanceMeters', label: tr('Distancia', 'Distance'), better: 'lower', kind: 'meters' },
  { key: 'driveSeconds', label: tr('Tiempo manejando', 'Driving time'), better: 'lower', kind: 'seconds' },
  { key: 'workSeconds', label: tr('Horas de trabajo', 'Working hours'), better: 'lower', kind: 'seconds' },
  { key: 'waitSeconds', label: tr('Espera en tiendas', 'Waiting at stores'), better: 'lower', kind: 'seconds' },
  { key: 'lateStops', label: tr('Paradas tarde', 'Late stops'), better: 'lower', kind: 'count' },
  { key: 'costCents', label: tr('Costo estimado', 'Estimated cost'), better: 'lower', kind: 'cents' },
  { key: 'co2Grams', label: tr('Emisiones de CO₂', 'CO₂ emissions'), better: 'lower', kind: 'grams' },
]

export interface ComparedRow {
  metric: Metric
  /** One value per scenario, in the order given; null when it was never optimized */
  values: (number | null)[]
  /** The scenarios with the best value; none when every value is the same or missing */
  best: number[]
  /** Each value minus the first scenario's, the one compared against; null for the first or a missing value */
  deltas: (number | null)[]
}

/**
 * Lines up the scenarios' numbers metric by metric, marking the best and how far each one is from the first.
 */
export function compareScenarios(scenarios: Pick<ScenarioSummary, 'kpis'>[]): ComparedRow[] {
  return METRICS.map((metric) => {
    const values = scenarios.map((scenario) => (scenario.kpis ? scenario.kpis[metric.key] : null))
    const present = values.filter((value): value is number => value !== null)
    const target = metric.better === 'lower' ? Math.min(...present) : Math.max(...present)
    const allSame = present.length < 2 || present.every((value) => value === present[0])
    const best = allSame ? [] : values.flatMap((value, index) => (value === target ? [index] : []))
    const base = values[0]
    const deltas = values.map((value, index) => (index === 0 || value === null || base === null ? null : value - base))
    return { metric, values, best, deltas }
  })
}

/** Whether a change is for the better, for the worse, or neither. */
export function deltaTone(metric: Metric, delta: number | null): 'better' | 'worse' | 'same' {
  if (delta === null || delta === 0) {
    return 'same'
  }
  return (delta < 0) === (metric.better === 'lower') ? 'better' : 'worse'
}

/** How many metrics each scenario wins outright or shares the best of. */
export function wins(rows: ComparedRow[], count: number): number[] {
  const totals = Array.from({ length: count }, () => 0)
  rows.forEach((row) => row.best.forEach((index) => (totals[index] += 1)))
  return totals
}
