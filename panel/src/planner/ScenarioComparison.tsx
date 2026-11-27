import { ArrowDownRight, ArrowUpRight, Crown, GitCompareArrows, X } from 'lucide-react'
import { useNavigate } from 'react-router'
import type { ScenarioSummary } from '../api/types'
import { Badge } from '../components/ui'
import { co2, distance, duration, money } from '../lib/format'
import { SCENARIO_STATUS, WEIGHT_PROFILES } from '../lib/labels'
import { compareScenarios, deltaTone, wins, type Metric } from './compare'
import './compare.css'
import { SCENARIO_TONE } from './PlansPage'
import { locale, tr } from '../lib/i18n'

function format(metric: Metric, value: number, currency: string): string {
  switch (metric.kind) {
    case 'meters':
      return distance(value)
    case 'seconds':
      return duration(value)
    case 'cents':
      return money(value, currency)
    case 'grams':
      return co2(value)
    default:
      return value.toLocaleString(locale)
  }
}

function formatDelta(metric: Metric, delta: number, currency: string): string {
  const sign = delta > 0 ? '+' : '−'
  return sign + format(metric, Math.abs(delta), currency)
}

/**
 * The chosen scenarios of a day side by side, metric by metric: the best of each row is marked, and every other
 * scenario shows how far it is from the first one chosen.
 */
export function ScenarioComparison({
  scenarios,
  currency,
  onRemove,
  onClose,
}: {
  scenarios: ScenarioSummary[]
  currency: string
  onRemove: (id: string) => void
  onClose: () => void
}) {
  const navigate = useNavigate()
  const rows = compareScenarios(scenarios)
  const won = wins(rows, scenarios.length)
  const top = Math.max(...won)
  const pending = scenarios.filter((scenario) => !scenario.kpis)

  return (
    <section className="compare-card" aria-labelledby="compare-title">
      <header className="compare-head">
        <div className="compare-title">
          <span className="compare-icon" aria-hidden>
            <GitCompareArrows />
          </span>
          <div>
            <h2 id="compare-title">{tr('Comparar escenarios', 'Compare scenarios')}</h2>
            <p className="muted">
              {tr('Las diferencias se miden contra', 'Differences are measured against')} <strong>{scenarios[0].name}</strong>.{' '}
              {tr('En verde, lo mejor de cada fila.', 'In green, the best of each row.')}
            </p>
          </div>
        </div>
        <button
          type="button"
          className="icon-button"
          aria-label={tr('Cerrar la comparación', 'Close the comparison')}
          title={tr('Cerrar', 'Close')}
          onClick={onClose}
        >
          <X />
        </button>
      </header>
      <div className="compare-scroll">
        <table className="compare-table">
          <thead>
            <tr>
              <th scope="col" className="compare-metric">
                {tr('Indicador', 'Indicator')}
              </th>
              {scenarios.map((scenario, index) => (
                <th key={scenario.id} scope="col">
                  <div className="compare-scenario">
                    <div className="compare-scenario-name">
                      <button type="button" className="link" onClick={() => void navigate(`/planes/${scenario.id}`)}>
                        {scenario.name}
                      </button>
                      <button
                        type="button"
                        className="compare-remove"
                        aria-label={tr(`Quitar ${scenario.name} de la comparación`, `Remove ${scenario.name} from the comparison`)}
                        title={tr('Quitar', 'Remove')}
                        onClick={() => onRemove(scenario.id)}
                      >
                        <X />
                      </button>
                    </div>
                    <span className="compare-profile">{WEIGHT_PROFILES[scenario.weightProfile].label}</span>
                    <div className="compare-badges">
                      {index === 0 && <Badge tone="info">Base</Badge>}
                      <Badge tone={SCENARIO_TONE[scenario.status]}>{SCENARIO_STATUS[scenario.status]}</Badge>
                      {scenario.score !== null && !scenario.feasible && <Badge tone="danger">{tr('Rompe reglas', 'Breaks rules')}</Badge>}
                    </div>
                  </div>
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.metric.key}>
                <th scope="row" className="compare-metric">
                  {row.metric.label}
                </th>
                {row.values.map((value, index) => {
                  const delta = row.deltas[index]
                  const tone = deltaTone(row.metric, delta)
                  return (
                    <td key={scenarios[index].id} className={row.best.includes(index) ? 'best' : undefined}>
                      {value === null ? (
                        <span className="muted">{tr('Sin optimizar', 'Not optimized')}</span>
                      ) : (
                        <>
                          <span className="compare-value">{format(row.metric, value, currency)}</span>
                          {delta !== null && delta !== 0 && (
                            <span className={`compare-delta ${tone}`}>
                              {delta > 0 ? <ArrowUpRight /> : <ArrowDownRight />}
                              {formatDelta(row.metric, delta, currency)}
                            </span>
                          )}
                        </>
                      )}
                    </td>
                  )
                })}
              </tr>
            ))}
          </tbody>
          <tfoot>
            <tr>
              <th scope="row" className="compare-metric">
                {tr('Mejor en', 'Best in')}
              </th>
              {won.map((count, index) => (
                <td key={scenarios[index].id} className={count === top && top > 0 ? 'leader' : undefined}>
                  {count === top && top > 0 && <Crown />}
                  {count} {count === 1 ? tr('indicador', 'indicator') : tr('indicadores', 'indicators')}
                </td>
              ))}
            </tr>
          </tfoot>
        </table>
      </div>
      {pending.length > 0 && (
        <p className="compare-note muted">
          {pending.map((scenario) => scenario.name).join(', ')}{' '}
          {pending.length === 1
            ? tr(
                'aún no se ha optimizado; ábrelo y optimízalo para ver sus números.',
                'has not been optimized yet; open it and optimize it to see its numbers.',
              )
            : tr(
                'aún no se han optimizado; ábrelos y optimízalos para ver sus números.',
                'have not been optimized yet; open them and optimize them to see their numbers.',
              )}
        </p>
      )}
    </section>
  )
}
