import { Lock, Send } from 'lucide-react'
import { useEffect, useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import { ButtonSpinner, ErrorMessage, Spinner } from '../components/ui'
import { isoDateOf, relativeDay, shortDate, timeOfDay } from '../lib/format'
import './chat.css'
import { tr } from '../lib/i18n'

/** One line of a conversation, whoever wrote it. */
export interface ChatMessage {
  id: string
  /** Written by the office: drawn on the right */
  mine: boolean
  author: string
  body: string
  at: string
  /** A detail under the text, such as the day a store prefers */
  note?: ReactNode
}

// Messages of one author this close together read as one block: the name and the gap show once
const GROUP_MS = 5 * 60_000

function dayLabel(iso: string): string {
  const day = isoDateOf(new Date(iso))
  return relativeDay(day) ?? shortDate(day)
}

/**
 * A conversation as chat bubbles, oldest first, with a separator per day: the other side on the left, the office on
 * the right. Scrolls to the newest message when one arrives. `fill` takes the height of its container (the inbox);
 * otherwise it stays short (the incident list in Monitoring).
 */
export function ChatView({
  messages,
  loading = false,
  error,
  empty,
  composer,
  fill = false,
}: {
  messages: ChatMessage[]
  loading?: boolean
  error?: unknown
  empty: ReactNode
  composer?: ReactNode
  fill?: boolean
}) {
  const log = useRef<HTMLDivElement>(null)
  const last = messages.at(-1)?.id
  useLayoutEffect(() => {
    const element = log.current
    if (element) {
      element.scrollTop = element.scrollHeight
    }
  }, [last, loading])

  return (
    <div className={`chat${fill ? ' fill' : ''}`}>
      <div className="chat-log" ref={log} aria-live="polite">
        {loading ? (
          <Spinner />
        ) : error ? (
          <ErrorMessage error={error} />
        ) : messages.length === 0 ? (
          <div className="chat-empty">{empty}</div>
        ) : (
          <ol className="chat-messages">
            {messages.map((message, index) => {
              const previous = messages[index - 1]
              const newDay = !previous || isoDateOf(new Date(previous.at)) !== isoDateOf(new Date(message.at))
              const continues =
                !newDay &&
                previous.mine === message.mine &&
                previous.author === message.author &&
                Date.parse(message.at) - Date.parse(previous.at) < GROUP_MS
              return (
                <li key={message.id} className="chat-item">
                  {newDay && (
                    <div className="chat-day" role="separator">
                      <span>{dayLabel(message.at)}</span>
                    </div>
                  )}
                  <div className={`chat-bubble-row${message.mine ? ' mine' : ''}${continues ? ' continues' : ''}`}>
                    {!continues && <span className="chat-author">{message.author}</span>}
                    <div className="chat-bubble">
                      <p>{message.body}</p>
                      {message.note && <small className="chat-note">{message.note}</small>}
                      <time className="chat-time" dateTime={message.at}>
                        {timeOfDay(message.at)}
                      </time>
                    </div>
                  </div>
                </li>
              )
            })}
          </ol>
        )}
      </div>
      {composer}
    </div>
  )
}

/** Why nobody can write here: the role only reads, a past day, an answer already sent. */
export function ChatClosed({ children }: { children: ReactNode }) {
  return (
    <p className="chat-closed">
      <Lock />
      <span>{children}</span>
    </p>
  )
}

/**
 * The box to write in. Enter sends and Shift+Enter breaks the line, as in any chat; the box grows with the text and
 * empties once the message is saved, so a failed send keeps what was written.
 */
export function ChatComposer({
  placeholder,
  maxLength,
  hint,
  sending,
  error,
  onSend,
  autoFocus = false,
}: {
  placeholder: string
  maxLength: number
  hint?: ReactNode
  sending: boolean
  error?: unknown
  onSend: (body: string) => Promise<unknown>
  autoFocus?: boolean
}) {
  const [draft, setDraft] = useState('')
  const box = useRef<HTMLTextAreaElement>(null)
  const text = draft.trim()
  const near = draft.length > maxLength * 0.8

  useEffect(() => {
    const element = box.current
    if (element) {
      element.style.height = 'auto'
      element.style.height = `${Math.min(element.scrollHeight, 160)}px`
    }
  }, [draft])

  const submit = () => {
    if (text && !sending) {
      onSend(text).then(
        () => setDraft(''),
        () => undefined,
      )
    }
  }

  return (
    <form
      className="chat-composer"
      onSubmit={(event) => {
        event.preventDefault()
        submit()
      }}
    >
      <ErrorMessage error={error} />
      <div className="chat-input">
        <textarea
          ref={box}
          aria-label={placeholder}
          placeholder={placeholder}
          rows={1}
          maxLength={maxLength}
          value={draft}
          autoFocus={autoFocus}
          onChange={(event) => setDraft(event.target.value)}
          onKeyDown={(event) => {
            if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
              event.preventDefault()
              submit()
            }
          }}
        />
        <button type="submit" className="chat-send" disabled={!text || sending} aria-label={tr('Enviar', 'Send')}>
          {sending ? <ButtonSpinner /> : <Send />}
        </button>
      </div>
      <div className="chat-hint">
        <span>{hint ?? tr('Enter envía · Shift+Enter cambia de línea', 'Enter sends · Shift+Enter adds a line')}</span>
        {near && (
          <span className={draft.length >= maxLength ? 'over' : undefined}>
            {draft.length}/{maxLength}
          </span>
        )}
      </div>
    </form>
  )
}
