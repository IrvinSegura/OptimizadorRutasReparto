import {
  CircleAlert,
  CircleCheck,
  Clock,
  LinkIcon,
  MailX,
  MapPin,
  Package,
  PackageCheck,
  PackageX,
  Printer,
  ReceiptText,
  Star,
  Truck,
  UserRound,
} from 'lucide-react'
import { lazy, Suspense, useCallback, useEffect, useRef, useState, type ReactNode } from 'react'
import { eventsUrl, fetchStop, rate, TrackingError, type Link, type PublicReceipt, type PublicStopView } from './api'
import { brandStyle, logoIdentity } from './brand'
import { Contact, OtherVisits, Requests, Unsubscribe } from './CustomerActions'
import {
  ago,
  dateTime,
  errorText,
  failureText,
  isPast,
  money,
  OUTCOME,
  PAYMENT,
  phaseOf,
  quantity,
  STEPS,
  stepIndex,
  time,
  windows,
  type Phase,
} from './format'

// The map library is most of the page's weight: the status shows first, the map when it is needed
const TrackMap = lazy(() => import('./TrackMap').then((module) => ({ default: module.TrackMap })))

// Without live updates (blocked by a proxy, too many viewers), the page still reads the stop every so often
const POLL_MS = 60_000

type State = { status: 'loading' } | { status: 'missing' } | { status: 'error' } | { status: 'ready'; stop: PublicStopView }

/**
 * Follows one delivery from the link in a notice: where it is, when it arrives, the truck while it comes here, what
 * the customer wants to tell the office, and the rating once it is done. /baja is the email's unsubscribe link.
 */
export function App({ link }: { link: Link | null }) {
  const token = link?.token ?? null
  const [state, setState] = useState<State>(token ? { status: 'loading' } : { status: 'missing' })

  // Polls, live events and the customer's own actions overlap: only the latest request may write
  const latest = useRef(0)

  const load = useCallback(async () => {
    if (!token) {
      return
    }
    const request = ++latest.current
    try {
      const stop = await fetchStop(token)
      if (request === latest.current) {
        setState({ status: 'ready', stop })
      }
    } catch (error) {
      if (request !== latest.current) {
        return
      }
      setState((current) =>
        error instanceof TrackingError && error.status === 404
          ? { status: 'missing' }
          : // A failed refresh keeps what the customer already sees
            current.status === 'ready'
            ? current
            : { status: 'error' },
      )
    }
  }, [token])

  useEffect(() => {
    void load()
    if (!token) {
      return
    }
    const timer = setInterval(() => void load(), POLL_MS)
    const events = new EventSource(eventsUrl(token))
    events.addEventListener('changed', () => void load())
    const refreshOnReturn = () => document.visibilityState === 'visible' && void load()
    document.addEventListener('visibilitychange', refreshOnReturn)
    return () => {
      clearInterval(timer)
      events.close()
      document.removeEventListener('visibilitychange', refreshOnReturn)
    }
  }, [token, load])

  const dark = useDarkScheme()
  const brandColor = state.status === 'ready' ? state.stop.brandColor : null
  useThemeColor(brandColor)

  return (
    <div
      className={state.status === 'ready' ? 'page' : 'page page-centered'}
      style={brandStyle(brandColor, dark)}
    >
      {state.status === 'loading' && <Loading />}
      {state.status === 'missing' && (
        <Notice icon={<LinkIcon />} title="Este enlace no existe o ya venció">
          Los enlaces de seguimiento funcionan hasta un mes después de la entrega. Si tienes dudas, contacta a quien te
          envió el pedido.
        </Notice>
      )}
      {state.status === 'error' && (
        <Notice icon={<CircleAlert />} title="No pudimos cargar tu entrega">
          Revisa tu conexión e intenta de nuevo en un momento.
          <button type="button" className="secondary" onClick={() => void load()}>
            Reintentar
          </button>
        </Notice>
      )}
      {state.status === 'ready' && token && link?.unsubscribe && (
        <Unsubscribe stop={state.stop} token={token} onDone={load} />
      )}
      {state.status === 'ready' && token && !link?.unsubscribe && (
        <Tracking stop={state.stop} token={token} onChanged={load} />
      )}
      <footer className="footer">Seguimiento de entregas</footer>
    </div>
  )
}

export function useDarkScheme(): boolean {
  const [dark, setDark] = useState(() => window.matchMedia('(prefers-color-scheme: dark)').matches)
  useEffect(() => {
    const media = window.matchMedia('(prefers-color-scheme: dark)')
    const onChange = () => setDark(media.matches)
    media.addEventListener('change', onChange)
    return () => media.removeEventListener('change', onChange)
  }, [])
  return dark
}

/** The phone's browser bar in the organization's color, once the page knows it. */
export function useThemeColor(color: string | null) {
  useEffect(() => {
    const meta = document.querySelector('meta[name="theme-color"]')
    if (!meta || !color) {
      return
    }
    const previous = meta.getAttribute('content')
    meta.setAttribute('content', color)
    return () => {
      if (previous) {
        meta.setAttribute('content', previous)
      }
    }
  }, [color])
}

/**
 * The logo link changes its signature every time the page reads the stop; the image keeps the first link of the same
 * file so it is not downloaded again each minute, and hides itself if the file cannot be shown.
 */
function useLogo(url: string | null): [string | null, () => void] {
  const [shown, setShown] = useState(url)
  const [failed, setFailed] = useState<string | null>(null)
  if (logoIdentity(url) !== logoIdentity(shown)) {
    setShown(url)
  }
  const identity = logoIdentity(shown)
  return [shown && failed !== identity ? shown : null, () => setFailed(identity)]
}

export function BrandMark({ name, logoUrl }: { name: string; logoUrl: string | null }) {
  const [logo, onError] = useLogo(logoUrl)
  if (logo) {
    return (
      <span className="brand-mark has-logo">
        <img src={logo} alt={`Logo de ${name}`} onError={onError} />
      </span>
    )
  }
  return (
    <span className="brand-mark" aria-hidden>
      {initials(name)}
    </span>
  )
}

export function Loading({ text = 'Buscando tu entrega…' }: { text?: string }) {
  return (
    <div className="card center" role="status">
      <span className="spinner" aria-hidden />
      <span className="muted">{text}</span>
    </div>
  )
}

export function Notice({ icon, title, children }: { icon: ReactNode; title: string; children: ReactNode }) {
  return (
    <div className="card notice">
      <span className="notice-icon">{icon}</span>
      <h1>{title}</h1>
      <p className="muted">{children}</p>
    </div>
  )
}

/** Up to two letters of the business name, so the page opens with its mark and not a generic icon */
export function initials(name: string): string {
  const words = name
    .split(/\s+/)
    .map((word) => word.replace(/[^\p{L}\p{N}]/gu, ''))
    .filter(Boolean)
  const letters = words.length > 1 ? words[0][0] + words[1][0] : (words[0] ?? '').slice(0, 2)
  return letters.toUpperCase() || '·'
}

const HEADLINE: Record<Phase, { icon: ReactNode; tone: string }> = {
  preparing: { icon: <Package />, tone: 'neutral' },
  onTheWay: { icon: <Truck />, tone: 'info' },
  next: { icon: <Truck />, tone: 'accent' },
  arrived: { icon: <MapPin />, tone: 'accent' },
  delivered: { icon: <PackageCheck />, tone: 'success' },
  failed: { icon: <PackageX />, tone: 'danger' },
  cancelled: { icon: <PackageX />, tone: 'neutral' },
}

function headline(stop: PublicStopView, phase: Phase): { title: string; detail: string } {
  const tz = stop.timeZone
  switch (phase) {
    case 'preparing':
      return {
        title: 'Tu pedido sale hoy',
        detail:
          stop.eta && !isPast(stop.eta)
            ? `Llegada estimada cerca de las ${time(stop.eta, tz)}`
            : 'Te avisaremos cuando salga',
      }
    case 'onTheWay':
      return {
        title: 'Tu pedido va en camino',
        detail:
          stop.stopsBefore > 0
            ? `${stop.stopsBefore === 1 ? 'Falta 1 entrega' : `Faltan ${stop.stopsBefore} entregas`} antes de la tuya`
            : 'Eres de las próximas entregas',
      }
    case 'next':
      return { title: '¡Vamos hacia ti!', detail: 'Eres la siguiente entrega' }
    case 'arrived':
      return { title: 'El repartidor llegó', detail: `Llegó a las ${time(stop.arrivedAt, tz)}` }
    case 'delivered':
      return {
        title: stop.status === 'PARTIALLY_DELIVERED' ? 'Entregamos parte de tu pedido' : 'Pedido entregado',
        detail: `Entregado a las ${time(stop.completedAt, tz)}`,
      }
    case 'failed': {
      const reason = failureText(stop.failureReason)
      const asked = stop.requests.some((request) => request.kind === 'RESCHEDULE')
      return {
        title: 'No pudimos entregar tu pedido',
        detail: `${reason ? `Fue porque ${reason}. ` : ''}${
          asked
            ? `Ya pediste otro día; ${stop.organizationName} lo reprograma.`
            : stop.canReschedule
              ? 'Elige abajo qué día te queda mejor.'
              : `${stop.organizationName} se pondrá en contacto contigo para reprogramarlo.`
        }`,
      }
    }
    case 'cancelled':
      return {
        title: 'Esta entrega se canceló',
        detail: `${stop.organizationName} la quitó de la ruta. Si no esperabas el cambio, comunícate con ellos.`,
      }
  }
}

function Tracking({ stop, token, onChanged }: { stop: PublicStopView; token: string; onChanged: () => Promise<void> }) {
  const phase = phaseOf(stop)
  const { title, detail } = headline(stop, phase)
  const look = HEADLINE[phase]
  const showEta = (phase === 'onTheWay' || phase === 'next' || phase === 'preparing') && stop.eta
  const current = stepIndex(phase)
  // A delivery that did not happen names the last step for what happened instead
  const ending = phase === 'failed' ? 'No entregado' : phase === 'cancelled' ? 'Cancelada' : null
  return (
    <>
      <header className="brand">
        <BrandMark name={stop.organizationName} logoUrl={stop.logoUrl} />
        <div>
          <strong>{stop.organizationName}</strong>
          <small>Seguimiento de entrega</small>
        </div>
      </header>

      <section className={`card hero tone-${look.tone}`}>
        <span className="hero-icon">{look.icon}</span>
        <div className="grow">
          <h1>{title}</h1>
          <p>{detail}</p>
        </div>
        {showEta &&
          (isPast(stop.eta) ? (
            phase !== 'preparing' && (
              <div className="eta">
                <small>Llega</small>
                <strong className="eta-soon">en cualquier momento</strong>
              </div>
            )
          ) : (
            <div className="eta">
              <small>{phase === 'next' ? 'Llega cerca de' : 'Estimado'}</small>
              <strong>{time(stop.eta, stop.timeZone)}</strong>
            </div>
          ))}
      </section>

      <ol className={`steps${ending ? ' failed' : ''}`} aria-label="Avance de la entrega">
        {STEPS.map((step, index) => (
          <li key={step.phase} className={index < current ? 'done' : index === current ? 'current' : ''}>
            <span className="dot" aria-hidden>
              {index < current || (index === current && phase === 'delivered') ? <CircleCheck /> : null}
            </span>
            <span>{index === 3 && ending ? ending : step.label}</span>
          </li>
        ))}
      </ol>

      {stop.destination && (phase === 'next' || phase === 'arrived' || phase === 'onTheWay') && (
        <section className="card flush">
          <Suspense fallback={<div className="map" aria-hidden />}>
            <TrackMap destination={stop.destination} vehicle={stop.vehicle?.point ?? null} />
          </Suspense>
          <p className="map-caption muted">
            {stop.vehicle
              ? `Ubicación del camión ${ago(stop.vehicle.recordedAt)}`
              : phase === 'onTheWay'
                ? 'Verás el camión en el mapa cuando seas la siguiente entrega.'
                : 'Esperando la ubicación del camión…'}
          </p>
        </section>
      )}

      {stop.receipt && <Receipt stop={stop} receipt={stop.receipt} />}

      {(stop.canRequest || stop.canReport || stop.canReschedule || stop.requests.length > 0) && (
        <Requests stop={stop} token={token} onSent={onChanged} />
      )}

      {(stop.canRate || stop.rating) && <Rating token={token} stop={stop} onRated={onChanged} />}

      {stop.contactPhone && (
        <Contact
          organizationName={stop.organizationName}
          customerName={stop.customerName}
          orderRefs={stop.orderRefs}
          phone={stop.contactPhone}
        />
      )}

      <section className="card details">
        <h2>Tu entrega</h2>
        <dl>
          <div>
            <dt>
              <UserRound />
              Cliente
            </dt>
            <dd>{stop.customerName}</dd>
          </div>
          {stop.address && (
            <div>
              <dt>
                <MapPin />
                Dirección
              </dt>
              <dd>{stop.address}</dd>
            </div>
          )}
          <div>
            <dt>
              <Clock />
              Horario de recepción
            </dt>
            <dd>{windows(stop.windows)}</dd>
          </div>
          {stop.orderRefs.length > 0 && (
            <div>
              <dt>
                <Package />
                Pedido
              </dt>
              <dd>{stop.orderRefs.join(', ')}</dd>
            </div>
          )}
          {stop.driverName && phase !== 'preparing' && (
            <div>
              <dt>
                <Truck />
                Repartidor
              </dt>
              <dd>{stop.driverName}</dd>
            </div>
          )}
        </dl>
      </section>

      {stop.otherVisits.length > 0 && <OtherVisits stop={stop} />}

      {!stop.unsubscribed && (
        <a className="quiet-link" href={`/s/${token}/baja`}>
          <MailX />
          Dejar de recibir avisos por correo
        </a>
      )}
    </>
  )
}

/**
 * The proof of delivery as the store keeps it: what arrived, who received it, what was paid, and the photos and
 * signature the driver took.
 */
function Receipt({ stop, receipt }: { stop: PublicStopView; receipt: PublicReceipt }) {
  const [zoom, setZoom] = useState<string | null>(null)
  const pending = receipt.amountDueCents - receipt.amountCollectedCents
  return (
    <section className="card receipt" aria-labelledby="receipt-title">
      <header className="receipt-head">
        <span className="receipt-icon" aria-hidden>
          <ReceiptText />
        </span>
        <div className="grow">
          <h2 id="receipt-title">Comprobante de entrega</h2>
          <small className="muted">{dateTime(receipt.recordedAt, stop.timeZone)}</small>
        </div>
        <button
          type="button"
          className="secondary small receipt-save"
          onClick={() => window.print()}
          aria-label="Guardar comprobante"
          title="Guardar comprobante"
        >
          <Printer />
          <span className="receipt-save-label">Guardar</span>
        </button>
      </header>

      {receipt.quantities.length > 0 && (
        <ul className="chips" aria-label="Lo que se entregó">
          {receipt.quantities.map((item) => (
            <li key={item.dimension}>{quantity(item.dimension, item.value)}</li>
          ))}
        </ul>
      )}

      {receipt.orders.length > 0 && (
        <ul className="receipt-orders">
          {receipt.orders.map((order, index) => (
            <li key={order.reference ?? index}>
              <span className="grow">
                <strong>{order.reference ? `Pedido ${order.reference}` : 'Pedido'}</strong>
                {order.reason && <small className="muted">{order.reason}</small>}
              </span>
              {order.outcome && <span className={`pill ${order.outcome.toLowerCase()}`}>{OUTCOME[order.outcome]}</span>}
            </li>
          ))}
        </ul>
      )}

      <dl className="receipt-facts">
        <div>
          <dt>Recibió</dt>
          <dd>{receipt.receivedBy ?? '—'}</dd>
        </div>
        {stop.driverName && (
          <div>
            <dt>Entregó</dt>
            <dd>{stop.driverName}</dd>
          </div>
        )}
        {(receipt.amountDueCents > 0 || receipt.amountCollectedCents > 0) && (
          <>
            <div>
              <dt>Total</dt>
              <dd>{money(receipt.amountDueCents, receipt.currency)}</dd>
            </div>
            <div>
              <dt>Pagado{receipt.paymentMethod ? ` · ${PAYMENT[receipt.paymentMethod]}` : ''}</dt>
              <dd>{money(receipt.amountCollectedCents, receipt.currency)}</dd>
            </div>
            {pending > 0 && (
              <div className="due">
                <dt>Por pagar</dt>
                <dd>{money(pending, receipt.currency)}</dd>
              </div>
            )}
          </>
        )}
        {receipt.returnedContainers > 0 && (
          <div>
            <dt>Envases devueltos</dt>
            <dd>{receipt.returnedContainers}</dd>
          </div>
        )}
      </dl>

      {(receipt.photoUrls.length > 0 || receipt.signatureUrl) && (
        <div className="evidence">
          {receipt.photoUrls.map((url, index) => (
            <button key={url} type="button" className="thumb" onClick={() => setZoom(url)} aria-label={`Ver foto ${index + 1}`}>
              <img src={url} alt="" loading="lazy" />
            </button>
          ))}
          {receipt.signatureUrl && (
            <figure className="signature">
              <img src={receipt.signatureUrl} alt="Firma de quien recibió" />
              <figcaption>Firma</figcaption>
            </figure>
          )}
        </div>
      )}

      {zoom && (
        <button type="button" className="lightbox" onClick={() => setZoom(null)} aria-label="Cerrar foto">
          <img src={zoom} alt="Foto de la entrega" />
        </button>
      )}
    </section>
  )
}

function Rating({ token, stop, onRated }: { token: string; stop: PublicStopView; onRated: () => Promise<void> }) {
  const [score, setScore] = useState(0)
  const [comment, setComment] = useState('')
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)

  if (stop.rating) {
    return (
      <section className="card rating done">
        <span className="hero-icon">
          <Star />
        </span>
        <div>
          <h2>¡Gracias por tu opinión!</h2>
          <Stars value={stop.rating.score} />
          {stop.rating.comment && <p className="muted">“{stop.rating.comment}”</p>}
        </div>
      </section>
    )
  }

  const submit = async () => {
    setSending(true)
    setError(null)
    try {
      await rate(token, score, comment)
      await onRated()
    } catch (failure) {
      setError(failure instanceof TrackingError ? errorText(failure.code) : errorText(null))
    } finally {
      setSending(false)
    }
  }

  return (
    <section className="card rating">
      <h2>¿Cómo estuvo tu entrega?</h2>
      <p className="muted">Tu calificación ayuda a {stop.organizationName} a mejorar.</p>
      <div className="star-picker" role="radiogroup" aria-label="Calificación">
        {[1, 2, 3, 4, 5].map((value) => (
          <button
            key={value}
            type="button"
            role="radio"
            aria-checked={score === value}
            aria-label={`${value} de 5`}
            className={value <= score ? 'on' : ''}
            onClick={() => setScore(value)}
          >
            <Star />
          </button>
        ))}
      </div>
      <label className="field">
        <span>Comentario (opcional)</span>
        <textarea rows={3} maxLength={500} value={comment} onChange={(event) => setComment(event.target.value)} />
      </label>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <button type="button" disabled={score === 0 || sending} onClick={() => void submit()}>
        {sending ? 'Enviando…' : 'Enviar calificación'}
      </button>
    </section>
  )
}

function Stars({ value }: { value: number }) {
  return (
    <span className="stars" aria-label={`${value} de 5`}>
      {[1, 2, 3, 4, 5].map((index) => (
        <Star key={index} className={index <= value ? 'on' : ''} />
      ))}
    </span>
  )
}
