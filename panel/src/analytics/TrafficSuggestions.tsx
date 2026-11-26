import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Car, Power, RefreshCw } from 'lucide-react'
import { analytics } from '../api/endpoints'
import { useSession } from '../api/session'
import type { TrafficBand, TrafficSuggestion } from '../api/types'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, EmptyState, ErrorMessage, Skeleton } from '../components/ui'
import { dateTime, integer, shortDate } from '../lib/format'
import { canAdminister, canPlan } from '../lib/labels'
import { percent } from './period'
import { locale, tr } from '../lib/i18n'

const DAY_KINDS = [
  { kind: 'WEEKDAY', label: tr('Lun a vie', 'Mon to Fri') },
  { kind: 'SATURDAY', label: tr('Sábado', 'Saturday') },
  { kind: 'SUNDAY', label: tr('Domingo', 'Sunday') },
] as const

const BANDS = [0, 7, 9, 13, 16, 20]
const BAND_END: Record<number, number> = { 0: 7, 7: 9, 9: 13, 13: 16, 16: 20, 20: 24 }

const QUERY_KEY = ['analytics', 'traffic']

/** "×1.45" */
function factorLabel(factor: number): string {
  return `×${factor.toLocaleString(locale, { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
}

function minutesLabel(value: number): string {
  return `${value.toLocaleString(locale, { maximumFractionDigits: 1 })} min`
}

/**
 * How much longer than the routing engine the trucks really take, by kind of day and hour, and what that would have
 * changed on the last two weeks. Learned factors change nothing until an administrator turns them on.
 */
export function TrafficSuggestions() {
  const session = useSession()
  const allowed = canPlan(session.role)
  const admin = canAdminister(session.role)
  const toast = useToast()
  const queryClient = useQueryClient()
  const traffic = useQuery({ queryKey: QUERY_KEY, queryFn: analytics.traffic, enabled: allowed })
  const learn = useMutation({
    mutationFn: analytics.learnTraffic,
    onSuccess: (data) => queryClient.setQueryData(QUERY_KEY, data),
  })
  const activation = useMutation({
    mutationFn: (enabled: boolean) => analytics.setTrafficEnabled(enabled),
    onSuccess: (data) => {
      queryClient.setQueryData(QUERY_KEY, data)
      toast.success(
        data.enabled ? tr('Factores de tráfico activados', 'Traffic factors turned on') : tr('Factores de tráfico desactivados', 'Traffic factors turned off'),
        data.enabled
          ? tr('Las próximas optimizaciones, cambios del día y ETA los usan.', 'Upcoming optimizations, same-day changes and ETAs use them.')
          : tr('Los tiempos vuelven a ser los del motor de ruteo.', 'Times go back to the routing engine’s.'),
      )
    },
  })

  if (!allowed) {
    return null
  }
  const data = traffic.data
  return (
    <section className="results-section">
      <div className="results-section-head">
        <h2>
          <Car /> {tr('Tráfico aprendido', 'Learned traffic')}
        </h2>
        <p className="muted">
          {tr(
            'Cuánto más tardan los camiones que lo que dice el motor de ruteo, por franja y tipo de día, con los tramos reales de las últimas 8 semanas. Solo cambia los tiempos cuando un administrador lo activa.',
            'How much longer the trucks take than the routing engine says, by time band and kind of day, from the real legs of the last 8 weeks. It only changes the times once an admin turns it on.',
          )}
        </p>
      </div>
      <ErrorMessage error={traffic.error ?? learn.error ?? activation.error} />
      {!data ? (
        <div className="card">
          <div className="card-body">
            <Skeleton height={120} />
          </div>
        </div>
      ) : (
        <div className="card traffic-card">
          <div className="traffic-head">
            <div className="traffic-status">
              {data.enabled ? (
                <Badge tone="success">{tr('Activo', 'On')}</Badge>
              ) : (
                <Badge tone="neutral" title={tr('Los tiempos son los del motor de ruteo', 'The times are the routing engine’s')}>
                  {tr('Sin activar', 'Not on')}
                </Badge>
              )}
              <span className="muted">
                {data.learnedAt
                  ? tr(`Aprendido ${dateTime(data.learnedAt)}`, `Learned ${dateTime(data.learnedAt)}`)
                  : tr('Aún no se ha calculado', 'Not worked out yet')}{' '}
                · {tr(`${integer(data.legs)} tramos`, `${integer(data.legs)} legs`)}
              </span>
            </div>
            <div className="traffic-actions">
              <button type="button" className="secondary sm" disabled={learn.isPending} onClick={() => learn.mutate()}>
                {learn.isPending ? <ButtonSpinner /> : <RefreshCw />}
                {tr('Recalcular', 'Recalculate')}
              </button>
              <button
                type="button"
                className={data.enabled ? 'secondary sm' : 'sm'}
                disabled={!admin || activation.isPending || (!data.enabled && data.factors.length === 0)}
                title={
                  !admin
                    ? tr('Solo un administrador puede activarlos', 'Only an admin can turn them on')
                    : !data.enabled && data.factors.length === 0
                      ? tr('Primero hace falta aprenderlos', 'They need to be learned first')
                      : undefined
                }
                onClick={() => activation.mutate(!data.enabled)}
              >
                {activation.isPending ? <ButtonSpinner /> : <Power />}
                {data.enabled ? tr('Desactivar', 'Turn off') : tr('Activar', 'Turn on')}
              </button>
            </div>
          </div>
          {data.factors.length === 0 ? (
            <EmptyState icon={Car} title={tr('Todavía no hay tráfico aprendido', 'No learned traffic yet')} compact>
              {tr(
                `Se aprende de los tramos de rutas terminadas con llegada registrada; cada franja necesita al menos ${data.minSamples}. Se recalcula cada noche.`,
                `It is learned from the legs of finished routes with a recorded arrival; each band needs at least ${data.minSamples}. It is recalculated every night.`,
              )}
            </EmptyState>
          ) : (
            <>
              {data.backtest && <Backtest suggestion={data} />}
              <FactorTable bands={data.factors} />
            </>
          )}
        </div>
      )}
    </section>
  )
}

function Backtest({ suggestion }: { suggestion: TrafficSuggestion }) {
  const test = suggestion.backtest!
  return (
    <div className="traffic-backtest">
      <div>
        <span className="traffic-label">{tr('Error de la ETA al iniciar', 'ETA error at start')}</span>
        <span className="traffic-compare">
          <span className="muted">{minutesLabel(test.etaErrorBeforeMinutes)}</span>
          <span aria-hidden>→</span>
          <strong>{minutesLabel(test.etaErrorAfterMinutes)}</strong>
          {test.improvement !== null && (
            <Badge tone={test.improvement > 0 ? 'success' : 'warning'} plain>
              {test.improvement > 0 ? '−' : '+'}
              {percent(Math.abs(test.improvement))}
            </Badge>
          )}
        </span>
      </div>
      <div>
        <span className="traffic-label">{tr('Error por tramo', 'Error per leg')}</span>
        <span className="traffic-compare">
          <span className="muted">{minutesLabel(test.legErrorBeforeMinutes)}</span>
          <span aria-hidden>→</span>
          <strong>{minutesLabel(test.legErrorAfterMinutes)}</strong>
        </span>
      </div>
      <p className="muted">
        {tr(
          `Sin factores contra con factores: aprendidos hasta el ${shortDate(test.trainedTo)} y probados del ${shortDate(test.testedFrom)} al ${shortDate(test.testedTo)} en ${integer(test.routes)} rutas y ${integer(test.stops)} paradas, repitiendo cada ruta desde su salida.`,
          `Without factors against with factors: learned up to ${shortDate(test.trainedTo)} and tested from ${shortDate(test.testedFrom)} to ${shortDate(test.testedTo)} on ${integer(test.routes)} routes and ${integer(test.stops)} stops, replaying each route from its start.`,
        )}
      </p>
    </div>
  )
}

function FactorTable({ bands }: { bands: TrafficBand[] }) {
  const kinds = DAY_KINDS.filter(({ kind }) => bands.some((band) => band.dayKind === kind))
  const cell = (kind: string, from: number) => bands.find((band) => band.dayKind === kind && band.fromHour === from)
  return (
    <div className="table-wrap">
      <table className="data-table traffic-table">
        <thead>
          <tr>
            <th scope="col">{tr('Sale entre', 'Leaves between')}</th>
            {kinds.map(({ kind, label }) => (
              <th key={kind} scope="col" className="num">
                {label}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {BANDS.map((from) => (
            <tr key={from}>
              <th scope="row">
                {from}:00 {tr('y', 'and')} {BAND_END[from]}:00
              </th>
              {kinds.map(({ kind }) => {
                const band = cell(kind, from)
                return (
                  <td key={kind} className="num">
                    {!band ? (
                      <span className="muted">—</span>
                    ) : (
                      <span
                        className={band.factor >= 1.25 ? 'traffic-factor slow' : 'traffic-factor'}
                        title={
                          band.samples === 0
                            ? tr('Pocos tramos en esta franja: usa el factor de todo el día', 'Few legs in this band: it uses the whole-day factor')
                            : tr(`${integer(band.samples)} tramos`, `${integer(band.samples)} legs`)
                        }
                      >
                        {band.samples === 0 && <span className="muted">≈ </span>}
                        {factorLabel(band.factor)}
                      </span>
                    )}
                  </td>
                )
              })}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
