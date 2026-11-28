import { CalendarDays, Coffee, PackageCheck, PackageX, RefreshCw, Truck, Wallet, WifiOff } from 'lucide-react'
import { useCallback, useEffect, useState } from 'react'
import { OfflineError, driverJson } from '../api/client'
import { ErrorText, Screen, Spinner } from '../components/ui'
import { longDay, money, time } from '../lib/format'
import type { DriverDay, RouteSummary } from '../api/types'
import type { Go } from './navigation'

const DAYS = 14

type State = { status: 'loading' } | { status: 'offline' } | { status: 'error' } | { status: 'ready'; routes: RouteSummary[] }

function minutes(seconds: number): string {
  const total = Math.round(seconds / 60)
  return total < 60 ? `${total} min` : `${Math.floor(total / 60)} h ${total % 60} min`
}

/**
 * The driver's last two weeks: how each route went and the cash handed in, to answer "did I deliver there on
 * Tuesday?" without calling the office. Needs signal: the phone keeps only today.
 */
export function HistoryScreen({ day, go }: { day: DriverDay; go: Go }) {
  const [state, setState] = useState<State>({ status: 'loading' })
  const tz = day.settings.timeZone

  const load = useCallback(async () => {
    setState({ status: 'loading' })
    try {
      setState({ status: 'ready', routes: await driverJson<RouteSummary[]>(`/api/v1/driver/routes/history?days=${DAYS}`) })
    } catch (error) {
      setState({ status: error instanceof OfflineError ? 'offline' : 'error' })
    }
  }, [])

  useEffect(() => void load(), [load])

  return (
    <Screen title="Días anteriores" subtitle={`Tus últimos ${DAYS} días con ruta`} onBack={() => go({ name: 'route' })} backLabel="Ruta">
      {state.status === 'loading' && (
        <div className="card empty-line">
          <Spinner />
          <span>Buscando tus rutas…</span>
        </div>
      )}
      {(state.status === 'offline' || state.status === 'error') && (
        <div className="card empty">
          {state.status === 'offline' ? <WifiOff /> : <CalendarDays />}
          <div>
            <h2>{state.status === 'offline' ? 'Sin señal' : 'No se pudo cargar'}</h2>
            <ErrorText>
              {state.status === 'offline'
                ? 'El historial se consulta en línea; el teléfono solo guarda la ruta de hoy.'
                : 'Intenta de nuevo en un momento.'}
            </ErrorText>
          </div>
          <button className="secondary block" onClick={() => void load()}>
            <RefreshCw />
            Reintentar
          </button>
        </div>
      )}
      {state.status === 'ready' && state.routes.length === 0 && (
        <div className="card empty">
          <CalendarDays />
          <div>
            <h2>Sin rutas anteriores</h2>
            <p className="muted">Aquí verás cómo te fue cada día.</p>
          </div>
        </div>
      )}
      {state.status === 'ready' && state.routes.length > 0 && (
        <ol className="history">
          {state.routes.map((route) => {
            const counted = route.cashCountedCents
            const difference = counted === null ? 0 : counted - route.cashCollectedCents
            return (
              <li key={route.id} className="card history-day">
                <div className="history-head">
                  <strong>{longDay(route.serviceDate)}</strong>
                  <span className="muted">
                    <Truck />
                    {route.vehicleName}
                  </span>
                </div>
                <div className="history-stats">
                  <span className="stat ok">
                    <PackageCheck />
                    {route.stopsDelivered} entregadas
                  </span>
                  {route.stopsFailed > 0 && (
                    <span className="stat bad">
                      <PackageX />
                      {route.stopsFailed} sin entregar
                    </span>
                  )}
                  {route.stopsOpen > 0 && <span className="stat">{route.stopsOpen} sin cerrar</span>}
                  <span className="muted">de {route.stopsTotal}</span>
                </div>
                <dl className="history-facts">
                  <div>
                    <dt>Horario</dt>
                    <dd className="num">
                      {route.startedAt ? `${time(route.startedAt, tz)} a ${time(route.completedAt, tz)}` : 'No salió'}
                    </dd>
                  </div>
                  {route.breakSeconds > 0 && (
                    <div>
                      <dt>
                        <Coffee />
                        Descansos
                      </dt>
                      <dd>{minutes(route.breakSeconds)}</dd>
                    </div>
                  )}
                  {(route.cashCollectedCents > 0 || counted !== null) && (
                    <div>
                      <dt>
                        <Wallet />
                        Efectivo
                      </dt>
                      <dd className="num">
                        {money(route.cashCollectedCents, route.currency)}
                        {counted !== null && difference !== 0 && (
                          <small className={difference < 0 ? 'bad' : 'ok'}>
                            {' '}
                            · entregaste {money(counted, route.currency)}
                          </small>
                        )}
                      </dd>
                    </div>
                  )}
                </dl>
              </li>
            )
          })}
        </ol>
      )}
    </Screen>
  )
}
