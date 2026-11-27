import { type KeyboardEvent } from 'react'
import { useSearchParams } from 'react-router'
import { tr } from '../lib/i18n'
import {
  MAX_DAYS,
  daysIn,
  defaultRange,
  inSource,
  matchesSearch,
  sourceFilterOf,
  useInbox,
  type SourceFilter,
} from './inbox'

/**
 * The inbox as the address describes it: the days, the filters, the search and the open conversation, plus what the
 * list shows with them and how to change them.
 */
export function useInboxView() {
  const [params, setParams] = useSearchParams()
  const initial = defaultRange()
  const from = params.get('desde') ?? initial.from
  const to = params.get('hasta') ?? initial.to
  const showAll = params.get('vista') === 'todos'
  const source = sourceFilterOf(params.get('tipo'))
  const query = params.get('buscar') ?? ''
  const openKey = params.get('abrir')
  const days = daysIn(from, to)
  const rangeError =
    days < 1
      ? tr('La fecha final es anterior a la inicial.', 'The end date is before the start date.')
      : days > MAX_DAYS
        ? tr(`Elige ${MAX_DAYS} días como máximo.`, `Choose ${MAX_DAYS} days at most.`)
        : null
  const inbox = useInbox(from, to)
  const isDefaultRange = from === initial.from && to === initial.to

  // The chips count what the list would show with each of them
  const scoped = inbox.items.filter((item) => (showAll || item.pending) && matchesSearch(item, query))
  const counts: Record<SourceFilter, number> = {
    todos: scoped.length,
    choferes: scoped.filter((item) => inSource(item, 'choferes')).length,
    tiendas: scoped.filter((item) => inSource(item, 'tiendas')).length,
  }
  // The open conversation stays in the list after it is answered, so it does not jump away while reading it
  const shown = inbox.items.filter(
    (item) =>
      (showAll || item.pending || item.key === openKey) && inSource(item, source) && matchesSearch(item, query),
  )
  const open = inbox.items.find((item) => item.key === openKey)

  const update = (changes: Record<string, string | null>) => {
    const next = new URLSearchParams(params)
    for (const [key, value] of Object.entries(changes)) {
      if (value === null || value === '') {
        next.delete(key)
      } else {
        next.set(key, value)
      }
    }
    setParams(next, { replace: true })
  }

  // Arrow keys walk the list like a mail client; the open row follows
  const onListKey = (event: KeyboardEvent<HTMLElement>) => {
    if (event.key !== 'ArrowDown' && event.key !== 'ArrowUp') {
      return
    }
    event.preventDefault()
    const index = shown.findIndex((item) => item.key === openKey)
    const next = shown[Math.min(shown.length - 1, Math.max(0, index + (event.key === 'ArrowDown' ? 1 : -1)))]
    if (next) {
      update({ abrir: next.key })
      document.getElementById(`inbox-${next.key}`)?.focus()
    }
  }
  return { from, to, showAll, source, query, openKey, rangeError, inbox, isDefaultRange, counts, shown, open, update, onListKey }
}
