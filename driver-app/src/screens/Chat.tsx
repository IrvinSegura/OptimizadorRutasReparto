import { MessagesSquare, RefreshCw, Send, WifiOff } from 'lucide-react'
import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react'
import { ApiError, OfflineError, driverJson } from '../api/client'
import { ErrorText, Screen, Spinner } from '../components/ui'
import { rejection, time } from '../lib/format'
import type { DriverChat, DriverDay } from '../api/types'
import type { Go } from './navigation'

type State = { status: 'loading' } | { status: 'offline' } | { status: 'error' } | { status: 'ready'; chat: DriverChat }

const MAX_MESSAGE = 1000
// While open, the office's answers show up without touching anything
const REFRESH_MS = 20_000

/**
 * Today's general conversation with the office, for what is not an incident: a question, a delay, a change of plans.
 * Needs signal: the messages live on the server, not on the phone.
 */
export function ChatScreen({ day, go }: { day: DriverDay; go: Go }) {
  const tz = day.settings.timeZone
  const [state, setState] = useState<State>({ status: 'loading' })
  const [draft, setDraft] = useState('')
  // Kept until the server takes it: sending again after a lost answer does not repeat the message
  const [messageId, setMessageId] = useState(() => crypto.randomUUID())
  const [sending, setSending] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const end = useRef<HTMLDivElement>(null)
  const text = draft.trim()

  // A slow refresh must not overwrite the chat a later one (or a sent message) already loaded
  const latest = useRef(0)

  const load = useCallback(async (quiet = false) => {
    const request = ++latest.current
    if (!quiet) {
      setState({ status: 'loading' })
    }
    try {
      const chat = await driverJson<DriverChat>('/api/v1/driver/messages')
      if (request === latest.current) {
        setState({ status: 'ready', chat })
      }
    } catch (failure) {
      if (!quiet && request === latest.current) {
        setState({ status: failure instanceof OfflineError ? 'offline' : 'error' })
      }
    }
  }, [])

  useEffect(() => void load(), [load])
  useEffect(() => {
    const timer = setInterval(() => void load(true), REFRESH_MS)
    return () => clearInterval(timer)
  }, [load])

  const count = state.status === 'ready' ? state.chat.messages.length : 0
  useEffect(() => {
    end.current?.scrollIntoView({ block: 'end' })
  }, [count])

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    if (!text || sending) {
      return
    }
    setSending(true)
    setError(null)
    try {
      const chat = await driverJson<DriverChat>('/api/v1/driver/messages', { id: messageId, body: text })
      setState({ status: 'ready', chat })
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
    <Screen
      title="Oficina"
      subtitle="Conversación de hoy"
      onBack={() => go({ name: 'incidents', incidentId: null })}
      backLabel="Mensajes"
    >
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
      {state.status === 'ready' && (
        <div className="stack">
          {state.chat.messages.length === 0 ? (
            <p className="muted">
              Escribe a la oficina lo que necesites: una duda, un retraso, un cambio. Te avisamos cuando responda.
            </p>
          ) : (
            <ol className="thread">
              {state.chat.messages.map((message) => (
                <li key={message.id} className={message.author === 'DRIVER' ? 'mine' : 'theirs'}>
                  <small>
                    {message.author === 'DRIVER' ? 'Tú' : 'Oficina'} · {time(message.createdAt, tz)}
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
          <div ref={end} />
        </div>
      )}
    </Screen>
  )
}
