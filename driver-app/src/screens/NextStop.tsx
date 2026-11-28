import { ChevronRight, MapPin, Navigation, PackageCheck } from 'lucide-react'
import type { DriverDay, Stop } from '../api/types'
import { money, time, windows } from '../lib/format'
import { expectedArrival, useEtas } from '../route/etas'
import type { Go } from './navigation'
import { mapsLink } from './StopParts'

/**
 * Where to go now, big enough to read at a glance from the cab: the store, when and how much to collect.
 */
export function NextStop({ day, stop, go }: { day: DriverDay; stop: Stop; go: Go }) {
  const tz = day.settings.timeZone
  const etas = useEtas()
  const here = stop.status === 'ARRIVED'
  const charge = stop.amountDueCents > 0 && day.settings.cashOnDelivery
  return (
    <div className={`next-stop${here ? ' here' : ''}`}>
      <div className="next-stop-top">
        <span className="next-stop-label">
          <span className="pulse" aria-hidden />
          {here ? 'Estás en' : 'Siguiente parada'}
        </span>
        <span className="next-stop-seq">Parada {stop.sequence}</span>
      </div>
      <div className="next-stop-head">
        <strong>{stop.customerName}</strong>
        {stop.address && (
          <small>
            <MapPin />
            {stop.address}
          </small>
        )}
      </div>
      <dl className="next-stop-facts">
        <div>
          <dt>Llegada</dt>
          <dd className="num">{time(expectedArrival(stop, etas), tz)}</dd>
        </div>
        {charge && (
          <div>
            <dt>Cobrar</dt>
            <dd className="num">{money(stop.amountDueCents, day.settings.currency)}</dd>
          </div>
        )}
        <div>
          <dt>Horario de recepción</dt>
          <dd>{windows(stop.windows)}</dd>
        </div>
      </dl>
      <div className="next-stop-actions">
        <a className="button secondary" href={mapsLink(stop)} target="_blank" rel="noreferrer">
          <Navigation />
          Navegar
        </a>
        <button onClick={() => go(here ? { name: 'deliver', stopId: stop.id } : { name: 'stop', stopId: stop.id })}>
          {here ? <PackageCheck /> : <ChevronRight />}
          {here ? 'Entregar' : 'Ver parada'}
        </button>
      </div>
    </div>
  )
}
