import { Truck, Warehouse } from 'lucide-react'
import type { DriverDay } from '../api/types'
import { longDay, money, time } from '../lib/format'
import type { RouteSummary } from './useRouteSummary'

const ROUTE_STATUS = {
  ASSIGNED: 'Por iniciar',
  STARTED: 'En ruta',
  COMPLETED: 'Terminada',
} as const

/** The truck, the day, how far along the route is and, with cash on delivery, the money of the day. */
export function RouteHero({ day, summary }: { day: DriverDay; summary: RouteSummary }) {
  const route = day.route!
  const settings = day.settings
  const tz = settings.timeZone
  const { closed, total, percent, due, collected } = summary
  return (
    <div className="route-hero">
      <div className="route-hero-head">
        <span className="route-hero-icon" aria-hidden>
          <Truck />
        </span>
        <div className="grow">
          <h1>{route.vehicleName}</h1>
          <p>{[route.plate, longDay(day.serviceDate)].filter(Boolean).join(' · ')}</p>
        </div>
        <span className={`route-status route-status-${route.status.toLowerCase()}`}>
          {ROUTE_STATUS[route.status]}
        </span>
      </div>

      <div className="route-progress">
        <div className="route-progress-text">
          <span>
            <strong>{closed}</strong> de {total} paradas
          </span>
          <span className="num">{percent}%</span>
        </div>
        <div
          className="meter"
          role="progressbar"
          aria-label="Paradas cerradas"
          aria-valuemin={0}
          aria-valuemax={total}
          aria-valuenow={closed}
        >
          <span style={{ width: `${percent}%` }} />
        </div>
      </div>

      <dl className="kpis">
        <div>
          <dt>{route.startedAt ? 'Salió' : 'Salida'}</dt>
          <dd>{time(route.startedAt ?? route.plannedStart, tz)}</dd>
        </div>
        <div>
          <dt>Regreso</dt>
          <dd>{time(route.completedAt ?? route.plannedEnd, tz)}</dd>
        </div>
        {settings.cashOnDelivery && (
          <>
            <div>
              <dt>Por cobrar</dt>
              <dd>{money(due, settings.currency)}</dd>
            </div>
            <div>
              <dt>Cobrado</dt>
              <dd>{money(collected, settings.currency)}</dd>
            </div>
          </>
        )}
      </dl>

      {route.depotName && (
        <p className="route-hero-depot">
          <Warehouse />
          {route.returnDepot ? (
            <span>
              Sale de <strong>{route.depotName}</strong> y termina en <strong>{route.returnDepotName}</strong>
            </span>
          ) : (
            <span>
              Sale y regresa a <strong>{route.depotName}</strong>
            </span>
          )}
        </p>
      )}
    </div>
  )
}
