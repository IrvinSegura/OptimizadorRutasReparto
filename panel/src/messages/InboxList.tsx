import { Check, MessageCircle, Search, Store, TriangleAlert, X } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { isoDateOf, relativeDay, shortDate, timeOfDay, today } from '../lib/format'
import { tr } from '../lib/i18n'
import { initials, summarize, type InboxItem } from './inbox'

/** "10:40 a. m." today, "Ayer" or "12 nov." further back: the time beside each row. */
function when(iso: string): string {
  const day = isoDateOf(new Date(iso))
  const relative = relativeDay(day)
  if (day === today()) {
    return timeOfDay(iso)
  }
  return relative ?? shortDate(day).split(' ').slice(1, 3).join(' ')
}

export function dayHeading(day: string): string {
  return relativeDay(day) ?? shortDate(day)
}

export function SearchBox({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  // Typing stays local and reaches the address a moment later, so each key does not rewrite the history
  const [text, setText] = useState(value)
  const latest = useRef(onChange)
  latest.current = onChange
  useEffect(() => setText(value), [value])
  useEffect(() => {
    if (text === value) {
      return
    }
    const timer = setTimeout(() => latest.current(text.trim()), 250)
    return () => clearTimeout(timer)
  }, [text, value])
  return (
    <label className="inbox-search">
      <Search aria-hidden />
      <input
        type="search"
        placeholder={tr('Buscar chofer, tienda o mensaje', 'Search driver, store or message')}
        aria-label={tr('Buscar en mensajes', 'Search messages')}
        value={text}
        onChange={(event) => setText(event.target.value)}
      />
      {text && (
        <button type="button" className="inbox-search-clear" aria-label={tr('Borrar búsqueda', 'Clear search')} onClick={() => setText('')}>
          <X />
        </button>
      )}
    </label>
  )
}

export function ListSkeleton() {
  return (
    <div className="inbox-skeleton" aria-busy="true" aria-label={tr('Cargando conversaciones', 'Loading conversations')}>
      {Array.from({ length: 6 }, (_, index) => (
        <div key={index} className="inbox-skeleton-row">
          <span className="skeleton circle" />
          <span className="inbox-skeleton-lines">
            <span className="skeleton" style={{ width: '55%', height: 11 }} />
            <span className="skeleton" style={{ width: '85%', height: 9 }} />
          </span>
        </div>
      ))}
    </div>
  )
}

export function Avatar({ name, source, size = 'md' }: { name: string; source: InboxItem['source']; size?: 'md' | 'lg' }) {
  const Icon = source === 'store' ? Store : source === 'chat' ? MessageCircle : TriangleAlert
  return (
    <span className={`inbox-avatar ${source} ${size}`} aria-hidden>
      {initials(name)}
      <span className="inbox-avatar-tag">
        <Icon />
      </span>
    </span>
  )
}

export function InboxRow({ item, active, onOpen }: { item: InboxItem; active: boolean; onOpen: () => void }) {
  const summary = summarize(item)
  return (
    <button
      id={`inbox-${item.key}`}
      type="button"
      className={`inbox-row${item.pending ? ' pending' : ''}${active ? ' active' : ''}`}
      aria-current={active ? 'true' : undefined}
      onClick={onOpen}
    >
      <Avatar name={summary.name} source={item.source} />
      <span className="inbox-main">
        <span className="inbox-line">
          <strong className="inbox-name">{summary.name}</strong>
          <time className="inbox-time" dateTime={item.at}>
            {when(item.at)}
          </time>
        </span>
        <span className="inbox-line">
          <span className="inbox-topic">
            {summary.topic}
            {summary.vehicle && <span className="inbox-vehicle"> · {summary.vehicle}</span>}
          </span>
        </span>
        <span className="inbox-line">
          <span className="inbox-preview">{summary.preview}</span>
          {item.pending ? (
            <span className="inbox-dot" title={tr('Sin responder', 'Unanswered')} aria-label={tr('Sin responder', 'Unanswered')} />
          ) : (
            <span className="inbox-done" title={doneLabel(item)}>
              <Check aria-label={doneLabel(item)} />
            </span>
          )}
        </span>
      </span>
    </button>
  )
}

/** Why an item no longer waits: the office answered, or handled the incident without writing. */
function doneLabel(item: InboxItem): string {
  return item.source === 'driver' && item.thread.lastAuthor !== 'OFFICE' ? tr('Atendido', 'Handled') : tr('Respondido', 'Answered')
}
