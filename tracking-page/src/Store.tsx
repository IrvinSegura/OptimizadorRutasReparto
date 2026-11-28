import { DIMENSION_UNITS } from '@shared'
import {
  CalendarDays,
  CircleAlert,
  CircleCheck,
  CircleX,
  LinkIcon,
  Minus,
  PackageCheck,
  PackageOpen,
  Pencil,
  Plus,
  TriangleAlert,
} from 'lucide-react'
import { useCallback, useEffect, useState } from 'react'
import {
  confirmOffer,
  declineOffer,
  fetchStore,
  sendRequest,
  TrackingError,
  type Dimension,
  type StoreDelivery,
  type StoreOffer,
  type StoreView,
} from './api'
import { BrandMark, Loading, Notice, useDarkScheme, useThemeColor } from './App'
import { brandStyle } from './brand'
import { Contact, isOpen, PROBLEMS, VisitList } from './CustomerActions'
import { day, errorText, quantity, time } from './format'

type State = { status: 'loading' } | { status: 'missing' } | { status: 'error' } | { status: 'ready'; store: StoreView }

/**
 * The store's own page, opened from the suggested-order message or a link the office shares: the order to confirm,
 * change or skip, what is coming and what came lately, and reporting a problem with a delivery.
 */
export function StorePage({ token }: { token: string }) {
  const [state, setState] = useState<State>({ status: 'loading' })

  const load = useCallback(async () => {
    try {
      setState({ status: 'ready', store: await fetchStore(token) })
    } catch (error) {
      setState((current) =>
        error instanceof TrackingError && error.status === 404
          ? { status: 'missing' }
          : current.status === 'ready'
            ? current
            : { status: 'error' },
      )
    }
  }, [token])

  useEffect(() => {
    document.title = 'Tus pedidos'
  }, [])

  useEffect(() => {
    void load()
    const refreshOnReturn = () => document.visibilityState === 'visible' && void load()
    document.addEventListener('visibilitychange', refreshOnReturn)
    return () => document.removeEventListener('visibilitychange', refreshOnReturn)
  }, [load])

  const dark = useDarkScheme()
  const brandColor = state.status === 'ready' ? state.store.brandColor : null
  useThemeColor(brandColor)

  return (
    <div className={state.status === 'ready' ? 'page' : 'page page-centered'} style={brandStyle(brandColor, dark)}>
      {state.status === 'loading' && <Loading text="Buscando tus pedidos…" />}
      {state.status === 'missing' && (
        <Notice icon={<LinkIcon />} title="Este enlace no existe o ya venció">
          Pide un enlace nuevo a quien te surte, o espera su próximo mensaje.
        </Notice>
      )}
      {state.status === 'error' && (
        <Notice icon={<CircleAlert />} title="No pudimos cargar tus pedidos">
          Revisa tu conexión e intenta de nuevo en un momento.
          <button type="button" className="secondary" onClick={() => void load()}>
            Reintentar
          </button>
        </Notice>
      )}
      {state.status === 'ready' && <Store store={state.store} token={token} onChanged={load} />}
      <footer className="footer">Pedidos y entregas</footer>
    </div>
  )
}

function Store({ store, token, onChanged }: { store: StoreView; token: string; onChanged: () => Promise<void> }) {
  const coming = store.deliveries.filter((delivery) => isOpen(delivery.status)).reverse()
  const past = store.deliveries.filter((delivery) => !isOpen(delivery.status))
  const reportable = store.deliveries.filter((delivery) => delivery.canReport)
  return (
    <>
      <header className="brand">
        <BrandMark name={store.organizationName} logoUrl={store.logoUrl} />
        <div>
          <strong>{store.organizationName}</strong>
          <small>Tus pedidos</small>
        </div>
      </header>

      <p className="store-name">
        <strong>{store.customerName}</strong>
        {(store.label || store.address) && <span className="muted">{store.label ?? store.address}</span>}
      </p>

      {store.offer && <Offer store={store} offer={store.offer} token={token} onChanged={onChanged} />}

      <section className="card visits" aria-labelledby="deliveries-title">
        <h2 id="deliveries-title">
          <CalendarDays />
          Tus pedidos y entregas
        </h2>
        {coming.length > 0 && <VisitList title="En camino y próximas" visits={coming} timeZone={store.timeZone} />}
        {past.length > 0 && <VisitList title="Recientes" visits={past} timeZone={store.timeZone} />}
        {store.deliveries.length === 0 && (
          <p className="muted">Aquí verás tus entregas del último mes y las que vienen en camino.</p>
        )}
        {store.deliveries.length > 0 && (
          <p className="muted small">Toca una entrega para ver su comprobante, fotos y firma.</p>
        )}
      </section>

      {reportable.length > 0 && <ReportProblem store={store} deliveries={reportable} onSent={onChanged} />}

      {store.contactPhone && (
        <Contact
          organizationName={store.organizationName}
          customerName={store.customerName}
          orderRefs={store.offer?.orderRef ? [store.offer.orderRef] : []}
          phone={store.contactPhone}
        />
      )}
    </>
  )
}

const DIMENSION_NAMES: Record<Dimension, string> = {
  WEIGHT: 'Peso',
  VOLUME: 'Volumen',
  BOXES: 'Cajas',
  PALLETS: 'Tarimas',
  UNITS: 'Piezas',
}

/** One tap on + or − moves a kilogram, a tenth of a cubic meter, or one box, pallet or piece. */
function stepOf(dimension: Dimension): number {
  return dimension === 'VOLUME' ? 100_000 : (DIMENSION_UNITS[dimension]?.factor ?? 1)
}

function summary(dimensions: Dimension[], values: number[]): string {
  return dimensions
    .map((dimension, index) => (values[index] > 0 ? quantity(dimension, values[index]) : null))
    .filter(Boolean)
    .join(' · ')
}

function Offer({
  store,
  offer,
  token,
  onChanged,
}: {
  store: StoreView
  offer: StoreOffer
  token: string
  onChanged: () => Promise<void>
}) {
  const [editing, setEditing] = useState(offer.status === 'OFFERED')
  const [values, setValues] = useState<number[]>(offer.ordered ?? offer.suggested)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const delivery = day(offer.deliveryDate)
  const deadline = time(offer.respondBy, store.timeZone)
  // A dimension the forecast left at zero stays hidden unless the store already asked for it
  const shown = store.dimensions
    .map((dimension, index) => ({ dimension, index }))
    .filter(({ index }) => offer.suggested[index] > 0 || (offer.ordered?.[index] ?? 0) > 0)
  const changed = values.some((value, index) => value !== offer.suggested[index])

  const act = async (action: () => Promise<StoreOffer>) => {
    setBusy(true)
    setError(null)
    try {
      const answered = await action()
      setValues(answered.ordered ?? answered.suggested)
      setEditing(false)
      await onChanged()
    } catch (failure) {
      setError(errorText(failure instanceof TrackingError ? failure.code : null))
    } finally {
      setBusy(false)
    }
  }

  const set = (index: number, value: number) =>
    setValues((current) => current.map((old, position) => (position === index ? Math.max(0, Math.round(value)) : old)))

  if (!offer.open) {
    const closed =
      offer.status === 'CONFIRMED'
        ? { tone: 'success', icon: <PackageCheck />, title: `Tu pedido ${offer.orderRef} llega el ${delivery}`, detail: summary(store.dimensions, offer.ordered ?? []) }
        : offer.status === 'DECLINED'
          ? { tone: 'neutral', icon: <CircleX />, title: `Sin pedido para el ${delivery}`, detail: 'Nos dijiste «esta vez no».' }
          : {
              tone: 'neutral',
              icon: <PackageOpen />,
              title: 'Ya pasó la hora para responder',
              detail: `Si necesitas algo para el ${delivery}, comunícate con ${store.organizationName}.`,
            }
    return (
      <section className={`card hero tone-${closed.tone}`}>
        <span className="hero-icon">{closed.icon}</span>
        <div className="grow">
          <h1>{closed.title}</h1>
          <p>{closed.detail}</p>
        </div>
      </section>
    )
  }

  const heading =
    offer.status === 'CONFIRMED'
      ? { tone: 'success', icon: <PackageCheck />, title: `Pedido confirmado · ${offer.orderRef}` }
      : offer.status === 'DECLINED'
        ? { tone: 'neutral', icon: <CircleX />, title: `Sin pedido para el ${delivery}` }
        : { tone: 'accent', icon: <PackageOpen />, title: '¿Te mandamos lo de siempre?' }

  return (
    <section className="card offer" aria-labelledby="offer-title">
      <div className={`hero tone-${heading.tone}`}>
        <span className="hero-icon">{heading.icon}</span>
        <div className="grow">
          <h1 id="offer-title">{heading.title}</h1>
          <p>
            {offer.status === 'DECLINED'
              ? `¿Cambiaste de opinión? Puedes pedirlo antes de las ${deadline}.`
              : `Llega el ${delivery}. ${offer.status === 'CONFIRMED' ? 'Puedes cambiarlo' : 'Responde'} antes de las ${deadline}.`}
          </p>
        </div>
      </div>

      {!editing && offer.status === 'CONFIRMED' && (
        <p className="offer-summary">{summary(store.dimensions, offer.ordered ?? [])}</p>
      )}

      {editing && (
        <div className="quantities" role="group" aria-label="Cantidades">
          {shown.map(({ dimension, index }) => {
            const unit = DIMENSION_UNITS[dimension] ?? { factor: 1, many: dimension.toLowerCase() }
            const step = stepOf(dimension)
            const display = values[index] / unit.factor
            return (
              <div key={dimension} className="quantity-row">
                <span className="grow">
                  <strong>{DIMENSION_NAMES[dimension] ?? dimension}</strong>
                  {values[index] !== offer.suggested[index] && (
                    <small className="muted">Lo de siempre: {quantity(dimension, offer.suggested[index])}</small>
                  )}
                </span>
                <div className="stepper">
                  <button
                    type="button"
                    className="secondary"
                    aria-label={`Menos ${DIMENSION_NAMES[dimension] ?? dimension}`}
                    disabled={busy || values[index] <= 0}
                    onClick={() => set(index, values[index] - step)}
                  >
                    <Minus />
                  </button>
                  <label>
                    <span className="visually-hidden">{DIMENSION_NAMES[dimension] ?? dimension}</span>
                    <input
                      type="number"
                      inputMode="decimal"
                      min={0}
                      step={step / unit.factor}
                      value={Number.isFinite(display) ? Number(display.toFixed(2)) : 0}
                      disabled={busy}
                      onChange={(event) => set(index, Number(event.target.value || 0) * unit.factor)}
                    />
                  </label>
                  <button
                    type="button"
                    className="secondary"
                    aria-label={`Más ${DIMENSION_NAMES[dimension] ?? dimension}`}
                    disabled={busy}
                    onClick={() => set(index, values[index] + step)}
                  >
                    <Plus />
                  </button>
                  <span className="unit">{unit.many}</span>
                </div>
              </div>
            )
          })}
        </div>
      )}

      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}

      <div className="actions">
        {editing ? (
          <>
            {offer.status === 'OFFERED' && (
              <button
                type="button"
                className="secondary"
                disabled={busy}
                onClick={() => void act(() => declineOffer(token, offer.id))}
              >
                Esta vez no
              </button>
            )}
            {offer.status !== 'OFFERED' && (
              <button
                type="button"
                className="secondary"
                disabled={busy}
                onClick={() => {
                  setEditing(false)
                  setValues(offer.ordered ?? offer.suggested)
                }}
              >
                Cancelar
              </button>
            )}
            <button
              type="button"
              disabled={busy || values.every((value) => value === 0)}
              onClick={() => void act(() => confirmOffer(token, offer.id, values))}
            >
              <CircleCheck />
              {busy ? 'Guardando…' : changed ? 'Confirmar con cambios' : 'Confirmar pedido'}
            </button>
          </>
        ) : offer.status === 'CONFIRMED' ? (
          <>
            <button
              type="button"
              className="secondary"
              disabled={busy}
              onClick={() => void act(() => declineOffer(token, offer.id))}
            >
              Esta vez no
            </button>
            <button type="button" className="secondary" disabled={busy} onClick={() => setEditing(true)}>
              <Pencil />
              Cambiar cantidades
            </button>
          </>
        ) : (
          <button type="button" disabled={busy} onClick={() => setEditing(true)}>
            Mejor sí, mándalo
          </button>
        )}
      </div>
    </section>
  )
}

/**
 * A problem with something already delivered: which delivery, what happened. It reaches the office like the report
 * from that delivery's own page, and the answer arrives by WhatsApp and shows on that page.
 */
function ReportProblem({
  store,
  deliveries,
  onSent,
}: {
  store: StoreView
  deliveries: StoreDelivery[]
  onSent: () => Promise<void>
}) {
  const [open, setOpen] = useState(false)
  const [delivery, setDelivery] = useState(deliveries[0].token)
  const [message, setMessage] = useState('')
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [sent, setSent] = useState<string | null>(null)

  const submit = async () => {
    setSending(true)
    setError(null)
    try {
      await sendRequest(delivery, 'PROBLEM', message, null)
      setSent(delivery)
      setOpen(false)
      setMessage('')
      await onSent()
    } catch (failure) {
      setError(errorText(failure instanceof TrackingError ? failure.code : null))
    } finally {
      setSending(false)
    }
  }

  return (
    <section className="card requests" aria-labelledby="report-title">
      <div>
        <h2 id="report-title">¿Algo salió mal con una entrega?</h2>
        <p className="muted">Si algo faltó o llegó mal, cuéntanos y {store.organizationName} lo revisa.</p>
      </div>
      {!open && (
        <button type="button" className="secondary" onClick={() => setOpen(true)}>
          <TriangleAlert />
          Reportar un problema
        </button>
      )}
      {open && (
        <div className="request-form">
          <label className="field">
            <span>¿Qué entrega?</span>
            <select value={delivery} onChange={(event) => setDelivery(event.target.value)}>
              {deliveries.map((option) => (
                <option key={option.token} value={option.token}>
                  {day(option.serviceDate)}
                  {option.orderRefs.length > 0 ? ` · Pedido ${option.orderRefs.join(', ')}` : ''}
                </option>
              ))}
            </select>
          </label>
          <div className="choices" role="group" aria-label="Qué pasó">
            {PROBLEMS.map((problem) => (
              <button
                key={problem}
                type="button"
                className={`choice${message.startsWith(problem) ? ' on' : ''}`}
                onClick={() => setMessage(problem === 'Otro problema' ? '' : `${problem}: `)}
              >
                {problem}
              </button>
            ))}
          </div>
          <label className="field">
            <span>Cuéntanos qué pasó</span>
            <textarea
              rows={3}
              maxLength={500}
              value={message}
              placeholder="Ej. Llegaron 10 cajas y eran 12"
              onChange={(event) => setMessage(event.target.value)}
            />
          </label>
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          <div className="actions">
            <button type="button" className="secondary" onClick={() => setOpen(false)} disabled={sending}>
              Cancelar
            </button>
            <button type="button" disabled={sending || message.trim() === ''} onClick={() => void submit()}>
              {sending ? 'Enviando…' : 'Enviar'}
            </button>
          </div>
        </div>
      )}
      {sent && (
        <p className="sent" role="status">
          <CircleCheck />
          <span>
            Listo, la oficina ya recibió tu reporte. Te responde por WhatsApp y en{' '}
            <a href={`/s/${sent}`}>la página de esa entrega</a>.
          </span>
        </p>
      )}
    </section>
  )
}
