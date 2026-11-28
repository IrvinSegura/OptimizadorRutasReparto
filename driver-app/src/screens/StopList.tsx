import { ChevronRight, Clock, Map as MapIcon, PackageCheck } from 'lucide-react'
import { useState } from 'react'
import type { DriverDay, Stop } from '../api/types'
import { StatusBadge } from '../components/ui'
import { money, time, windows } from '../lib/format'
import { isOpen } from '../offline/local'
import { expectedArrival, useEtas } from '../route/etas'
import type { Go } from './navigation'
import { SequenceMark } from './StopParts'

/** The route's stops in order, filtered to the ones still to visit by default. */
export function StopList({
  day,
  next,
  closed,
  total,
  go,
}: {
  day: DriverDay
  next: Stop | undefined
  closed: number
  total: number
  go: Go
}) {
  const route = day.route!
  const settings = day.settings
  const tz = settings.timeZone
  const cash = settings.cashOnDelivery
  const etas = useEtas()
  // The stops still to visit first: the delivered ones only get in the way on the street
  const [filter, setFilter] = useState<'open' | 'closed' | 'all'>('open')
  const shown = route.stops.filter((stop) =>
    filter === 'all' ? true : filter === 'open' ? isOpen(stop) : !isOpen(stop),
  )

  return (
    <>
      <div className="list-head">
        <h2>Paradas</h2>
        <button className="secondary small" onClick={() => go({ name: 'map' })}>
          <MapIcon />
          Mapa
        </button>
        <div className="segmented compact" role="tablist" aria-label="Qué paradas ver">
          {(
            [
              ['open', 'Por visitar', total - closed],
              ['closed', 'Cerradas', closed],
              ['all', 'Todas', total],
            ] as const
          ).map(([value, label, count]) => (
            <button
              key={value}
              type="button"
              role="tab"
              aria-selected={filter === value}
              className={filter === value ? 'selected' : ''}
              onClick={() => setFilter(value)}
            >
              {label}
              <span className="count">{count}</span>
            </button>
          ))}
        </div>
      </div>

      {shown.length === 0 ? (
        <div className="card empty-line">
          {filter === 'open' ? (
            <>
              <PackageCheck />
              <span>No quedan paradas por visitar.</span>
            </>
          ) : (
            <>
              <Clock />
              <span>Todavía no cierras ninguna parada.</span>
            </>
          )}
        </div>
      ) : (
        <ol className="stops">
          {shown.map((stop) => {
            const isNext = stop.id === next?.id
            const open = isOpen(stop)
            return (
              <li
                key={stop.id}
                className={`status-${stop.status.toLowerCase()}${open ? '' : ' closed'}${isNext ? ' next' : ''}`}
              >
                <button className="stop-row" onClick={() => go({ name: 'stop', stopId: stop.id })}>
                  <SequenceMark status={stop.status} sequence={stop.sequence} />
                  <span className="stop-body">
                    <span className="stop-line">
                      <strong>{stop.customerName}</strong>
                      <span className="stop-time num">{time(expectedArrival(stop, etas), tz)}</span>
                    </span>
                    {stop.address && <small className="stop-address">{stop.address}</small>}
                    <span className="stop-meta">
                      {isNext ? (
                        <span className="badge badge-accent">
                          {stop.status === 'ARRIVED' ? 'Estás aquí' : 'Siguiente'}
                        </span>
                      ) : (
                        <StatusBadge status={stop.status} />
                      )}
                      <span className="stop-window">
                        <Clock />
                        {windows(stop.windows)}
                      </span>
                      {cash && open && stop.amountDueCents > 0 && (
                        <span className="stop-amount num">{money(stop.amountDueCents, settings.currency)}</span>
                      )}
                    </span>
                  </span>
                  <ChevronRight className="chevron" />
                </button>
              </li>
            )
          })}
        </ol>
      )}
    </>
  )
}
