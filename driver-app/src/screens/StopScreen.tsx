import { AlertTriangle, Clock, Info, KeyRound, MapPin, Navigation, Package, PackageCheck, PackageOpen, Phone, Redo2, X } from 'lucide-react'
import type { DriverDay, Stop } from '../api/types'
import { Screen, StatusBadge } from '../components/ui'
import { currentPoint } from '../device/gps'
import { FAILURE_REASONS, PAYMENT_METHODS, load, money, time, windows } from '../lib/format'
import { isOpen } from '../offline/local'
import { enqueue } from '../offline/sync'
import { expectedArrival, useEtas } from '../route/etas'
import type { Go } from './navigation'
import { SequenceMark, mapsLink } from './StopParts'

/**
 * Everything about one customer, and what the driver can do there. On a phone the actions come right after the
 * address; on a wide screen they stay in a column on the right.
 */
export function StopScreen({ day, stop, go }: { day: DriverDay; stop: Stop; go: Go }) {
  const route = day.route!
  const settings = day.settings
  const started = route.status === 'STARTED'
  const tz = settings.timeZone
  const etas = useEtas()
  const charge = stop.amountDueCents > 0 && settings.cashOnDelivery
  const carries = load(stop.delivery, settings.capacityDimensions)
  const picks = load(stop.pickup, settings.capacityDimensions)

  const arrive = async () => {
    const point = await currentPoint()
    await enqueue({
      kind: 'ARRIVE',
      routeId: route.id,
      stopId: stop.id,
      latitude: point?.latitude,
      longitude: point?.longitude,
    })
  }

  const skip = async () => {
    await enqueue({ kind: 'SKIP', routeId: route.id, stopId: stop.id })
    go({ name: 'route' })
  }

  return (
    <Screen
      title={stop.customerName}
      subtitle={`Parada ${stop.sequence} de ${route.stops.length}${stop.customerCode ? ` · ${stop.customerCode}` : ''}`}
      onBack={() => go({ name: 'route' })}
      backLabel="Ruta"
      width="wide"
    >
      <div className="detail-layout">
        <div className={`card stop-hero status-${stop.status.toLowerCase()}`}>
          <div className="stop-hero-top">
            <SequenceMark status={stop.status} sequence={stop.sequence} />
            <StatusBadge status={stop.status} />
            <span className="grow" />
            <span className="stop-hero-eta">
              <Clock />
              <span className="num">{time(expectedArrival(stop, etas), tz)}</span>
            </span>
          </div>
          {stop.address && (
            <div className="stop-hero-address">
              <MapPin />
              <span>{stop.address}</span>
            </div>
          )}
          <div className="quick-actions">
            <a className="button secondary" href={mapsLink(stop)} target="_blank" rel="noreferrer">
              <Navigation />
              Navegar
            </a>
            {stop.phone ? (
              <a className="button secondary" href={`tel:${stop.phone}`}>
                <Phone />
                Llamar
              </a>
            ) : (
              <button className="secondary" disabled>
                <Phone />
                Sin teléfono
              </button>
            )}
          </div>
        </div>

        <aside className="detail-side">
          {charge && (
            <div className="amount-card">
              <span>Por cobrar</span>
              <strong className="num">{money(stop.amountDueCents, settings.currency)}</strong>
            </div>
          )}

          {!started && route.status === 'ASSIGNED' && (
            <div className="note">
              <Info />
              <span>Inicia la ruta para registrar esta parada.</span>
            </div>
          )}

          {started && isOpen(stop) && (
            <div className="card actions">
              <div className="card-title">Acciones</div>
              {stop.status !== 'ARRIVED' && (
                <button className="lg" onClick={() => void arrive()}>
                  <MapPin />
                  Llegué
                </button>
              )}
              <button
                className={stop.status === 'ARRIVED' ? 'lg' : 'secondary'}
                onClick={() => go({ name: 'deliver', stopId: stop.id })}
              >
                <PackageCheck />
                Entregar
              </button>
              <button className="secondary danger" onClick={() => go({ name: 'fail', stopId: stop.id })}>
                <X />
                No se pudo entregar
              </button>
              <div className="grid-2">
                {stop.status !== 'SKIPPED' && (
                  <button className="secondary" onClick={() => void skip()}>
                    <Redo2 />
                    Después
                  </button>
                )}
                <button className="secondary" onClick={() => go({ name: 'incident', stopId: stop.id })}>
                  <AlertTriangle />
                  Incidente
                </button>
              </div>
            </div>
          )}

          {!isOpen(stop) && stop.proof && (
            <div className="card proof">
              <div className="card-title">
                <PackageCheck />
                Registro de la parada
              </div>
              <dl className="details">
                {stop.proof.receivedBy && (
                  <div>
                    <dt>Recibió</dt>
                    <dd>{stop.proof.receivedBy}</dd>
                  </div>
                )}
                <div>
                  <dt>Hora</dt>
                  <dd className="num">{time(stop.completedAt ?? stop.proof.recordedAt, tz)}</dd>
                </div>
                {stop.proof.amountCollectedCents > 0 && (
                  <div>
                    <dt>Cobrado</dt>
                    <dd className="num">
                      {money(stop.proof.amountCollectedCents, settings.currency)}
                      {stop.proof.paymentMethod ? ` · ${PAYMENT_METHODS[stop.proof.paymentMethod]}` : ''}
                    </dd>
                  </div>
                )}
                <div>
                  <dt>Evidencia</dt>
                  <dd>
                    {stop.proof.photos} foto(s){stop.proof.signed ? ' · firmado' : ''}
                  </dd>
                </div>
                {stop.failureReason && (
                  <div>
                    <dt>Motivo</dt>
                    <dd>{FAILURE_REASONS[stop.failureReason]}</dd>
                  </div>
                )}
              </dl>
            </div>
          )}
        </aside>

        <div className="detail-main">
          <div className="card">
            <div className="card-title">
              <Info />
              Detalles de la entrega
            </div>
            <dl className="details">
              <div>
                <dt>Llegada estimada</dt>
                <dd className="num">{time(expectedArrival(stop, etas), tz)}</dd>
              </div>
              <div>
                <dt>Horario de recepción</dt>
                <dd>{windows(stop.windows)}</dd>
              </div>
              {carries && (
                <div>
                  <dt>
                    <Package />
                    Lleva
                  </dt>
                  <dd>{carries}</dd>
                </div>
              )}
              {picks && (
                <div>
                  <dt>
                    <PackageOpen />
                    Recoge
                  </dt>
                  <dd>{picks}</dd>
                </div>
              )}
              <div>
                <dt>Pedidos</dt>
                <dd className="order-chips">
                  {stop.orders.map((order) => (
                    <span key={order.orderId} className="chip">
                      {order.orderRef ?? order.orderId.slice(0, 8)}
                    </span>
                  ))}
                </dd>
              </div>
            </dl>
          </div>

          {stop.accessNotes && (
            <div className="note">
              <KeyRound />
              <span>
                <strong>Acceso:</strong> {stop.accessNotes}
              </span>
            </div>
          )}
          {stop.notes.map((note) => (
            <div key={note} className="note">
              <Info />
              <span>{note}</span>
            </div>
          ))}
        </div>
      </div>
    </Screen>
  )
}
