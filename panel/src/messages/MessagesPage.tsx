import {
  CalendarRange,
  CheckCheck,
  Inbox,
  RotateCcw,
  Search,
  Store,
  Truck,
} from 'lucide-react'
import { useSession } from '../api/session'
import { DateInput } from '../components/pickers'
import { Badge, EmptyState, ErrorMessage, PageHeader } from '../components/ui'
import { shortDate } from '../lib/format'
import { canPlan } from '../lib/labels'
import { tr } from '../lib/i18n'
import { DriverChatConversation, IncidentConversation, StoreConversation } from './Conversations'
import { NoConversation } from './ConversationParts'
import { groupByDay, type SourceFilter } from './inbox'
import { InboxRow, ListSkeleton, SearchBox, dayHeading } from './InboxList'
import './messages.css'
import { useInboxView } from './useInboxView'

const SOURCES: { id: SourceFilter; label: string }[] = [
  { id: 'todos', label: tr('Todo', 'All') },
  { id: 'choferes', label: tr('Choferes', 'Drivers') },
  { id: 'tiendas', label: tr('Tiendas', 'Stores') },
]

/**
 * Everything someone wrote to the office, as an inbox: the conversations on the left, unanswered first by default,
 * and the open one on the right with its context and a box to answer. On a phone one side shows at a time.
 */
export function MessagesPage() {
  const session = useSession()
  const { from, to, showAll, source, query, openKey, rangeError, inbox, isDefaultRange, counts, shown, open, update, onListKey } =
    useInboxView()
  const writer = canPlan(session.role)

  return (
    <section className="page messages-page">
      <PageHeader
        eyebrow={
          <>
            <CalendarRange />
            <span>{isDefaultRange ? tr('Últimos 7 días', 'Last 7 days') : `${shortDate(from)} – ${shortDate(to)}`}</span>
          </>
        }
        title={
          <>
            {tr('Mensajes', 'Messages')}
            {inbox.pending > 0 && <Badge tone="warning">{tr(`${inbox.pending} sin responder`, `${inbox.pending} unanswered`)}</Badge>}
          </>
        }
        description={tr('Choferes y tiendas en un solo lugar: lo que espera respuesta aparece primero.', 'Drivers and stores in one place: whatever awaits a reply comes first.')}
        actions={
          <div className="inbox-range" role="group" aria-label={tr('Días', 'Days')}>
            <DateInput value={from} max={to} onChange={(next) => update({ desde: next })} showRelative={false} />
            <span className="inbox-range-dash" aria-hidden>
              –
            </span>
            <DateInput value={to} min={from} onChange={(next) => update({ hasta: next })} />
            {!isDefaultRange && (
              <button
                type="button"
                className="icon-button"
                title={tr('Volver a los últimos 7 días', 'Back to the last 7 days')}
                aria-label={tr('Volver a los últimos 7 días', 'Back to the last 7 days')}
                onClick={() => update({ desde: null, hasta: null })}
              >
                <RotateCcw />
              </button>
            )}
          </div>
        }
      />

      {rangeError && (
        <div className="alert alert-error" role="alert">
          <strong>{rangeError}</strong>
        </div>
      )}

      <div className="inbox" data-open={open ? 'true' : 'false'}>
        <aside className="inbox-pane" aria-label={tr('Conversaciones', 'Conversations')}>
          <div className="inbox-pane-head">
            <SearchBox value={query} onChange={(next) => update({ buscar: next })} />
            <div className="segmented inbox-filter" role="group" aria-label={tr('Qué mostrar', 'What to show')}>
              <button type="button" aria-pressed={!showAll} onClick={() => update({ vista: null })}>
                {tr('Sin responder', 'Unanswered')}
                {inbox.pending > 0 && <span className="inbox-count">{inbox.pending}</span>}
              </button>
              <button type="button" aria-pressed={showAll} onClick={() => update({ vista: 'todos' })}>
                {tr('Todos', 'All')}
              </button>
            </div>
            <div className="inbox-sources" role="group" aria-label={tr('Quién escribió', 'Who wrote')}>
              {SOURCES.map((item) => (
                <button
                  key={item.id}
                  type="button"
                  className="inbox-source"
                  aria-pressed={source === item.id}
                  onClick={() => update({ tipo: item.id === 'todos' ? null : item.id })}
                >
                  {item.id === 'choferes' && <Truck />}
                  {item.id === 'tiendas' && <Store />}
                  {item.label}
                  <span className="inbox-source-count">{counts[item.id]}</span>
                </button>
              ))}
            </div>
          </div>

          <ErrorMessage error={rangeError ? null : inbox.error} />

          <div className="inbox-scroll" onKeyDown={onListKey}>
            {inbox.isPending ? (
              <ListSkeleton />
            ) : rangeError ? null : shown.length === 0 ? (
              query ? (
                <EmptyState icon={Search} title={tr('Sin resultados', 'No results')} compact>
                  {tr(`Nada coincide con «${query}».`, `Nothing matches “${query}”.`)}
                </EmptyState>
              ) : showAll ? (
                <EmptyState icon={Inbox} title={tr('Sin mensajes', 'No messages')} compact>
                  {tr('Nadie escribió en estos días.', 'Nobody wrote in these days.')}
                </EmptyState>
              ) : (
                <EmptyState icon={CheckCheck} title={tr('Todo respondido', 'All answered')} tone="success" compact>
                  {tr('Nada espera a la oficina en estos días.', 'Nothing is waiting on the office in these days.')}
                </EmptyState>
              )
            ) : (
              groupByDay(shown).map((group) => (
                <section key={group.day} className="inbox-group" aria-label={dayHeading(group.day)}>
                  <h2 className="inbox-day">{dayHeading(group.day)}</h2>
                  <ul className="inbox-list">
                    {group.items.map((item) => (
                      <li key={item.key}>
                        <InboxRow item={item} active={item.key === openKey} onOpen={() => update({ abrir: item.key })} />
                      </li>
                    ))}
                  </ul>
                </section>
              ))
            )}
          </div>
        </aside>

        <section className="conversation-pane" aria-label={tr('Conversación', 'Conversation')}>
          {open?.source === 'driver' ? (
            <IncidentConversation
              key={open.key}
              item={open.thread}
              canWrite={writer}
              onBack={() => update({ abrir: null })}
            />
          ) : open?.source === 'chat' ? (
            <DriverChatConversation
              key={open.key}
              item={open.chat}
              canWrite={writer}
              onBack={() => update({ abrir: null })}
            />
          ) : open?.source === 'store' ? (
            <StoreConversation
              key={open.key}
              item={open.request}
              canWrite={writer}
              onBack={() => update({ abrir: null })}
            />
          ) : (
            <NoConversation pending={inbox.pending} loading={inbox.isPending} missing={Boolean(openKey)} />
          )}
        </section>
      </div>
    </section>
  )
}
