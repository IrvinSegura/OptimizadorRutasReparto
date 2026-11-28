import { AlertTriangle, Coffee, Flag, MessagesSquare, PackageCheck, Play } from 'lucide-react'
import type { DriverDay } from '../api/types'
import { currentPoint } from '../device/gps'
import { time } from '../lib/format'
import { isOpen, openBreak } from '../offline/local'
import { enqueue } from '../offline/sync'
import type { Go } from './navigation'
import { NextStop } from './NextStop'
import { RouteHero } from './RouteHero'
import { StartRouteCard } from './StartRouteCard'
import { StopList } from './StopList'
import { useRouteSummary } from './useRouteSummary'

// The stop screen lives in StopScreen.tsx; re-exported so existing imports keep working
export { StopScreen } from './StopScreen'

/**
 * The day at a glance: start the route, then each stop in order, then close the day. On a wide screen the route
 * stays on the left and the stops on the right.
 */
export function RouteScreen({ day, go }: { day: DriverDay; go: Go }) {
  const route = day.route!
  const tz = day.settings.timeZone
  const summary = useRouteSummary(route)
  const { closed, total, next } = summary

  const onBreak = openBreak(route)
  const pause = async (kind: 'START_BREAK' | 'END_BREAK') => {
    const point = kind === 'START_BREAK' ? await currentPoint() : null
    await enqueue({ kind, routeId: route.id, latitude: point?.latitude, longitude: point?.longitude })
  }

  const incident = (
    <div className="stack-tight">
      {!onBreak && (
        <button className="secondary block" onClick={() => void pause('START_BREAK')}>
          <Coffee />
          Tomar un descanso
        </button>
      )}
      <button className="secondary block" onClick={() => go({ name: 'incident', stopId: null })}>
        <AlertTriangle />
        Reportar incidente
      </button>
      <button className="secondary block" onClick={() => go({ name: 'incidents', incidentId: null })}>
        <MessagesSquare />
        Mensajes con la oficina
      </button>
    </div>
  )

  return (
    <section className="route-layout">
      <aside className="route-side">
        <RouteHero day={day} summary={summary} />

        {route.status === 'ASSIGNED' && <StartRouteCard route={route} go={go} />}

        {route.status === 'STARTED' && !route.stops.some(isOpen) && (
          <div className="card stack finish-card">
            <div>
              <h2>Paradas completas</h2>
              <p className="muted">Regresa a la base, haz el corte de caja y cierra el día.</p>
            </div>
            <button className="lg block" onClick={() => go({ name: 'finish' })}>
              <Flag />
              Terminar ruta
            </button>
          </div>
        )}

        {route.status === 'COMPLETED' && (
          <div className="card success-card">
            <PackageCheck />
            <div>
              <strong>Ruta terminada a las {time(route.completedAt, tz)}</strong>
              <p className="muted">Todas las paradas quedaron registradas.</p>
            </div>
          </div>
        )}

        {route.status === 'STARTED' && <div className="desktop-only">{incident}</div>}
      </aside>

      <div className="route-main">
        {onBreak && route.status === 'STARTED' && (
          <div className="card break-card" role="status">
            <Coffee />
            <div className="grow">
              <strong>En descanso desde las {time(onBreak.startedAt, tz)}</strong>
              <p className="muted">La oficina ve que estás en pausa, no retrasado.</p>
            </div>
            <button className="lg" onClick={() => void pause('END_BREAK')}>
              <Play />
              Seguir con la ruta
            </button>
          </div>
        )}
        {next && <NextStop day={day} stop={next} go={go} />}

        <StopList day={day} next={next} closed={closed} total={total} go={go} />

        {route.status === 'STARTED' && <div className="mobile-only">{incident}</div>}
      </div>
    </section>
  )
}
