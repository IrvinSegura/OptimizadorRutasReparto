import { AlertTriangle, MessagesSquare, RefreshCw, Send, WifiOff } from 'lucide-react'
import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { ApiError, OfflineError, driverJson } from '../api/client'
import { ErrorText, Screen, Spinner } from '../components/ui'
import { INCIDENT_KINDS, rejection, time } from '../lib/format'
import type { DriverDay, DriverIncident, IncidentKind } from '../api/types'
import type { Go } from './navigation'

type State =
  | { status: 'loading' }
  | { status: 'offline' }
  | { status: 'error' }
  | { status: 'ready'; incidents: DriverIncident[] }

const MAX_MESSAGE = 1000
// While a thread is open the office's answers show up without touching anything
const REFRESH_MS = 20_000

/**
 * What the driver reported today and the conversation with the office about each one. Needs signal: the messages
 * live on the server, not on the phone.
 */
export function IncidentsScreen({ day, incidentId, go }: { day: DriverDay; incidentId: string | null; go: Go }) {
  const [state, setState] = useState<State>({ status: 'loading' })
  const tz = day.settings.timeZone

  const load = useCallback(async (quiet = false) => {
    if (!quiet) {
      setState({ status: 'loading' })
    }
    try {
      setState({ status: 'ready', incidents: await driverJson<DriverIncident[]>('/api/v1/driver/incidents') })
    } catch (error) {
      if (!quiet) {
        setState({ status: error instanceof OfflineError ? 'offline' : 'error' })
      }
    }
  }, [])

  useEffect(() => void load(), [load])
  useEffect(() => {
    const timer = setInterval(() => void load(true), REFRESH_MS)
    return () => clearInterval(timer)
  }, [load])

  const replaced = (updated: DriverIncident) =>
    setState((current) =>
      current.status === 'ready'
        ? {
            status: 'ready',
            incidents: current.incidents.map((item) => (item.incident.id === updated.incident.id ? updated : item)),
          }
        : current,
    )

  const open = state.status === 'ready' ? state.incidents.find((item) => item.incident.id === incidentId) : undefined

  if (open) {
    return (
      <Screen
        title={INCIDENT_KINDS[open.incident.kind as IncidentKind] ?? 'Incidente'}
        subtitle={`${open.customerName ?? 'En ruta'} · ${time(open.incident.reportedAt, tz)}`}
        onBack={() => go({ name: 'incidents', incidentId: null })}
        backLabel="Mensajes"
      >
        <Thread item={open} timeZone={tz} onSent={replaced} />
      </Screen>
    )
  }

  return (
    <Screen
      title="Mensajes con la oficina"
      subtitle="Tu conversación del día y los incidentes que reportaste"
      onBack={() => go({ name: 'route' })}
      backLabel="Ruta"
    >
      <button className="card incident-row" onClick={() => go({ name: 'chat' })}>
        <MessagesSquare />
        <span className="grow">
          <strong>Escribir a la oficina</strong>
          <small className="muted">Una duda, un retraso, un cambio: lo que no es un incidente.</small>
        </span>
      </button>
      {state.status === 'loading' && (
        <div className="card empty-line">
          <Spinner />
          <span>Buscando tus mensajes…</span>
        </div>
      )}
      {(state.status === 'offline' || state.status === 'error') && (
        <div className="card empty">
          {state.status === 'offline' ? <WifiOff /> : <MessagesSquare />}
          <div>
            <h2>{state.status === 'offline' ? 'Sin señal' : 'No se pudo cargar'}</h2>
            <ErrorText>
              {state.status === 'offline'
                ? 'Los mensajes con la oficina necesitan señal.'
                : 'Intenta de nuevo en un momento.'}
            </ErrorText>
          </div>
          <button className="secondary block" onClick={() => void load()}>
            <RefreshCw />
            Reintentar
          </button>
        </div>
      )}
      {state.status === 'ready' && state.incidents.length === 0 && (
        <div className="card empty">
          <MessagesSquare />
          <div>
            <h2>Sin incidentes hoy</h2>
            <p className="muted">
              Reporta un incidente desde tu ruta para hablar con la oficina. Si lo reportaste sin señal, aparece aquí en
              cuanto se envíe.
            </p>
          </div>
        </div>
      )}
      {state.status === 'ready' && state.incidents.length > 0 && (
        <ul className="incident-list">
          {state.incidents.map(({ incident, customerName, messages }) => {
            const last = messages.at(-1)
            const answered = last?.author === 'OFFICE'
            return (
              <li key={incident.id}>
                <button className="card incident-row" onClick={() => go({ name: 'incidents', incidentId: incident.id })}>
                  <AlertTriangle />
                  <span className="grow">
                    <strong>{INCIDENT_KINDS[incident.kind as IncidentKind] ?? incident.kind}</strong>
                    <small className="muted">
                      {customerName ?? 'En ruta'} · {time(incident.reportedAt, tz)}
                      {incident.status === 'RESOLVED' && ' · atendido'}
                    </small>
                    {last && <small className="incident-last">{answered ? `Oficina: ${last.body}` : `Tú: ${last.body}`}</small>}
                  </span>
                  {answered && <span className="badge badge-info">Respuesta</span>}
                </button>
              </li>
            )
          })}
        </ul>
      )}
    </Screen>
  )
}

function Thread({ item, timeZone, onSent }: { item: DriverIncident; timeZone: string; onSent: (item: DriverIncident) => void }) {
  const [draft, setDraft] = useState('')
  // Kept until the server takes it: sending again after a lost answer does not repeat the message
  const [messageId, setMessageId] = useState(() => crypto.randomUUID())
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const text = draft.trim()

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (!text || sending) {
      return
    }
    setSending(true)
    setError(null)
    try {
      onSent(await driverJson<DriverIncident>(`/api/v1/driver/incidents/${item.incident.id}/messages`, {
        id: messageId,
        body: text,
      }))
      setDraft('')
      setMessageId(crypto.randomUUID())
    } catch (failure) {
      setError(
        failure instanceof OfflineError
          ? 'Sin señal: el mensaje no se envió. Intenta de nuevo cuando tengas señal.'
          : failure instanceof ApiError
            ? rejection(failure.code, failure.message)
            : 'No se pudo enviar. Intenta de nuevo.',
      )
    } finally {
      setSending(false)
    }
  }

  return (
    <div className="stack">
      {item.incident.description && (
        <div className="card">
          <small className="muted">Lo que reportaste</small>
          <p className="thread-text">{item.incident.description}</p>
        </div>
      )}
      {item.messages.length === 0 ? (
        <p className="muted">Escribe a la oficina qué necesitas; te avisamos cuando responda.</p>
      ) : (
        <ol className="thread">
          {item.messages.map((message) => (
            <li key={message.id} className={message.author === 'DRIVER' ? 'mine' : 'theirs'}>
              <small>
                {message.author === 'DRIVER' ? 'Tú' : 'Oficina'} · {time(message.createdAt, timeZone)}
              </small>
              <p className="thread-text">{message.body}</p>
            </li>
          ))}
        </ol>
      )}
      <form className="thread-form" onSubmit={(event) => void submit(event)}>
        <textarea
          aria-label="Mensaje a la oficina"
          placeholder="Escribe a la oficina…"
          rows={2}
          maxLength={MAX_MESSAGE}
          value={draft}
          onChange={(event) => setDraft(event.target.value)}
        />
        <button className="lg" disabled={!text || sending} aria-label="Enviar">
          {sending ? <Spinner /> : <Send />}
        </button>
      </form>
      {error && <ErrorText>{error}</ErrorText>}
    </div>
  )
}
