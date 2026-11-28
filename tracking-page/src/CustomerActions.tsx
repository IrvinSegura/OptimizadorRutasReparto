import {
  CalendarClock,
  CalendarDays,
  ChevronRight,
  CircleCheck,
  MailX,
  MessageCircle,
  MessageSquareText,
  Phone,
  TriangleAlert,
  UserX,
} from 'lucide-react'
import { useState, type ReactNode } from 'react'
import {
  sendRequest,
  TrackingError,
  unsubscribe,
  type PublicStopView,
  type PublicVisit,
  type RequestKind,
  type StopStatus,
} from './api'
import {
  addDays,
  dateTime,
  day,
  errorText,
  firstOtherDay,
  REQUEST,
  STATUS,
  telUrl,
  time,
  todayIn,
  whatsAppUrl,
} from './format'

/**
 * The office's phone. The driver's own number stays private: the office passes the message on.
 */
export function Contact({
  organizationName,
  customerName,
  orderRefs,
  phone,
}: {
  organizationName: string
  customerName: string
  orderRefs: string[]
  phone: string
}) {
  const reference = orderRefs.length > 0 ? ` (pedido ${orderRefs.join(', ')})` : ''
  const text = `Hola, les escribo de ${customerName}${reference}. `
  return (
    <section className="card contact" aria-labelledby="contact-title">
      <div>
        <h2 id="contact-title">¿Dudas con tu pedido?</h2>
        <p className="muted">Comunícate con {organizationName}; ellos le avisan al repartidor.</p>
      </div>
      <div className="actions">
        <a className="button secondary" href={telUrl(phone)}>
          <Phone />
          Llamar
        </a>
        <a className="button secondary" href={whatsAppUrl(phone, text)} target="_blank" rel="noopener noreferrer">
          <MessageCircle />
          WhatsApp
        </a>
      </div>
    </section>
  )
}

const BEFORE: { kind: RequestKind; icon: ReactNode; label: string; hint: string }[] = [
  { kind: 'NOT_AVAILABLE', icon: <UserX />, label: 'No habrá quien reciba', hint: 'Le avisamos al repartidor y a la oficina' },
  { kind: 'RESCHEDULE', icon: <CalendarClock />, label: 'Prefiero otro día', hint: 'La oficina reprograma tu pedido' },
  {
    kind: 'INSTRUCTIONS',
    icon: <MessageSquareText />,
    label: 'Indicaciones para el repartidor',
    hint: 'Dónde estacionarse, por quién preguntar',
  },
]

// One tap fills the start of the message; the customer adds the detail
export const PROBLEMS = ['Faltó producto', 'Producto dañado o caducado', 'Cobro equivocado', 'Otro problema']

const PLACEHOLDER: Partial<Record<RequestKind, string>> = {
  NOT_AVAILABLE: 'Ej. Abrimos hasta las 4 de la tarde',
  INSTRUCTIONS: 'Ej. Entrar por el portón de atrás y preguntar por Don Luis',
  PROBLEM: 'Ej. Llegaron 10 cajas y eran 12',
}

/**
 * What the customer tells the office: before the delivery, that nobody will be there, another day or how to
 * deliver; after it, a problem with what arrived. What they already said stays listed.
 */
export function Requests({ stop, token, onSent }: { stop: PublicStopView; token: string; onSent: () => Promise<void> }) {
  const [kind, setKind] = useState<RequestKind | null>(null)
  const [message, setMessage] = useState('')
  const [date, setDate] = useState('')
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const [sent, setSent] = useState<RequestKind | null>(null)
  // A failed delivery may be days old: the other day is never today or earlier
  const firstDay = firstOtherDay(stop.serviceDate, todayIn(stop.timeZone))

  const choose = (next: RequestKind) => {
    setKind(next === kind ? null : next)
    setMessage('')
    setDate(next === 'RESCHEDULE' ? firstDay : '')
    setError(null)
    setSent(null)
  }

  const needsMessage = kind === 'INSTRUCTIONS' || kind === 'PROBLEM'
  const ready =
    kind !== null && (!needsMessage || message.trim().length > 0) && (kind !== 'RESCHEDULE' || date !== '')

  const submit = async () => {
    if (!kind) {
      return
    }
    setSending(true)
    setError(null)
    try {
      await sendRequest(token, kind, message, kind === 'RESCHEDULE' ? date : null)
      setSent(kind)
      setKind(null)
      await onSent()
    } catch (failure) {
      setError(errorText(failure instanceof TrackingError ? failure.code : null))
    } finally {
      setSending(false)
    }
  }

  const title = stop.canReschedule
    ? '¿Cuándo te lo llevamos?'
    : stop.canReport
      ? '¿Todo llegó bien?'
      : stop.canRequest
        ? '¿Algo que debamos saber?'
        : 'Tus avisos'
  const hint = stop.canReschedule
    ? 'Propón otro día y la oficina reprograma tu pedido.'
    : stop.canReport
      ? 'Si algo faltó o llegó mal, cuéntanos y la oficina lo revisa.'
      : stop.canRequest
        ? 'Avísanos antes de que llegue el camión y nos ahorramos una vuelta.'
        : null
  return (
    <section className="card requests" aria-labelledby="requests-title">
      <div>
        <h2 id="requests-title">{title}</h2>
        {hint && <p className="muted">{hint}</p>}
      </div>

      {stop.canRequest && (
        <div className="options" role="group" aria-label="Qué quieres avisar">
          {BEFORE.map((option) => (
            <button
              key={option.kind}
              type="button"
              className={`option${kind === option.kind ? ' selected' : ''}`}
              aria-expanded={kind === option.kind}
              onClick={() => choose(option.kind)}
            >
              <span className="option-icon" aria-hidden>
                {option.icon}
              </span>
              <span className="grow">
                <strong>{option.label}</strong>
                <small>{option.hint}</small>
              </span>
            </button>
          ))}
        </div>
      )}

      {stop.canReschedule && kind !== 'RESCHEDULE' && (
        <button type="button" onClick={() => choose('RESCHEDULE')}>
          <CalendarClock />
          Proponer otro día
        </button>
      )}

      {stop.canReport && kind !== 'PROBLEM' && (
        <button type="button" className="secondary" onClick={() => choose('PROBLEM')}>
          <TriangleAlert />
          Reportar un problema
        </button>
      )}

      {kind && (
        <div className="request-form">
          {kind === 'PROBLEM' && (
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
          )}
          {kind === 'RESCHEDULE' && (
            <label className="field">
              <span>¿Qué día te queda mejor?</span>
              <input
                type="date"
                value={date}
                min={firstDay}
                max={addDays(firstDay, 29)}
                onChange={(event) => setDate(event.target.value)}
              />
            </label>
          )}
          <label className="field">
            <span>
              {kind === 'INSTRUCTIONS' ? 'Indicaciones' : kind === 'PROBLEM' ? 'Cuéntanos qué pasó' : 'Mensaje (opcional)'}
            </span>
            <textarea
              rows={3}
              maxLength={500}
              value={message}
              placeholder={PLACEHOLDER[kind]}
              onChange={(event) => setMessage(event.target.value)}
            />
          </label>
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}
          <div className="actions">
            <button type="button" className="secondary" onClick={() => setKind(null)} disabled={sending}>
              Cancelar
            </button>
            <button type="button" disabled={!ready || sending} onClick={() => void submit()}>
              {sending ? 'Enviando…' : 'Enviar'}
            </button>
          </div>
        </div>
      )}

      {sent && (
        <p className="sent" role="status">
          <CircleCheck />
          {sent === 'INSTRUCTIONS' ? 'Listo, el repartidor verá tus indicaciones.' : 'Listo, la oficina ya recibió tu aviso.'}
        </p>
      )}

      {stop.requests.length > 0 && (
        <ul className="request-list" aria-label="Lo que ya avisaste">
          {[...stop.requests].reverse().map((request) => (
            <li key={request.createdAt}>
              <strong>{REQUEST[request.kind]}</strong>
              {request.preferredDate && <span>Para el {day(request.preferredDate)}</span>}
              {request.message && <span className="muted">“{request.message}”</span>}
              <small className="muted">{dateTime(request.createdAt, stop.timeZone)}</small>
              {request.reply && (
                <div className="office-reply">
                  <strong>Respuesta de {stop.organizationName}</strong>
                  <span>{request.reply}</span>
                  {request.repliedAt && <small className="muted">{dateTime(request.repliedAt, stop.timeZone)}</small>}
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  )
}

export function isOpen(status: StopStatus): boolean {
  return status === 'PENDING' || status === 'ARRIVED' || status === 'SKIPPED'
}

/**
 * The same store's other deliveries: what comes next and what came lately, each opening its own page.
 */
export function OtherVisits({ stop }: { stop: PublicStopView }) {
  // The API sends the latest first: the coming ones read better soonest first
  const coming = stop.otherVisits.filter((visit) => isOpen(visit.status)).reverse()
  const past = stop.otherVisits.filter((visit) => !isOpen(visit.status))
  return (
    <section className="card visits" aria-labelledby="visits-title">
      <h2 id="visits-title">
        <CalendarDays />
        Tus otras entregas
      </h2>
      {coming.length > 0 && <VisitList title="Próximas" visits={coming} timeZone={stop.timeZone} />}
      {past.length > 0 && <VisitList title="Recientes" visits={past} timeZone={stop.timeZone} />}
    </section>
  )
}

export function VisitList({ title, visits, timeZone }: { title: string; visits: PublicVisit[]; timeZone: string }) {
  return (
    <div className="visit-group">
      <small className="muted">{title}</small>
      <ul>
        {visits.map((visit) => (
          <li key={visit.token}>
            <a href={`/s/${visit.token}`}>
              <span className="grow">
                <strong>{day(visit.serviceDate)}</strong>
                <small className="muted">
                  {visit.orderRefs.length > 0 ? `Pedido ${visit.orderRefs.join(', ')} · ` : ''}
                  {isOpen(visit.status) ? `cerca de las ${time(visit.time, timeZone)}` : `a las ${time(visit.time, timeZone)}`}
                </small>
              </span>
              <span className={`pill ${visit.status.toLowerCase()}`}>{STATUS[visit.status]}</span>
              <ChevronRight />
            </a>
          </li>
        ))}
      </ul>
    </div>
  )
}

/**
 * The email's "stop these emails" link: one tap to confirm, and the tracking link keeps working.
 */
export function Unsubscribe({ stop, token, onDone }: { stop: PublicStopView; token: string; onDone: () => Promise<void> }) {
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const confirm = async () => {
    setSending(true)
    setError(null)
    try {
      await unsubscribe(token)
      await onDone()
    } catch (failure) {
      setError(errorText(failure instanceof TrackingError ? failure.code : null))
    } finally {
      setSending(false)
    }
  }

  return (
    <div className="card notice">
      <span className="notice-icon">{stop.unsubscribed ? <CircleCheck /> : <MailX />}</span>
      <h1>{stop.unsubscribed ? 'Ya no recibirás estos correos' : '¿Dejar de recibir correos?'}</h1>
      <p className="muted">
        {stop.unsubscribed
          ? `${stop.organizationName} ya no te enviará avisos de entrega por correo. El enlace de seguimiento sigue funcionando.`
          : `Ya no recibirás por correo los avisos de entrega de ${stop.organizationName} para ${stop.customerName}.`}
      </p>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <div className="actions">
        {!stop.unsubscribed && (
          <button type="button" disabled={sending} onClick={() => void confirm()}>
            {sending ? 'Guardando…' : 'Sí, dejar de recibirlos'}
          </button>
        )}
        <a className="button secondary" href={`/s/${token}`}>
          Ver mi entrega
        </a>
      </div>
    </div>
  )
}
