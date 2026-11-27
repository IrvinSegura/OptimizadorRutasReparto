import { Activity, ArrowLeft, MessagesSquare } from 'lucide-react'
import { type ReactNode } from 'react'
import { Link } from 'react-router'
import { tr } from '../lib/i18n'
import { Avatar } from './InboxList'
import { capitalize, type InboxItem } from './inbox'

export function monitoringLink(serviceDate: string, routeId: string): string {
  return `/monitoreo?fecha=${serviceDate}&ruta=${routeId}`
}

export function NoConversation({ pending, loading, missing }: { pending: number; loading: boolean; missing: boolean }) {
  return (
    <div className="conversation-placeholder">
      <span className="conversation-placeholder-art" aria-hidden>
        <MessagesSquare />
      </span>
      <strong>{missing && !loading
          ? tr('Esta conversación ya no está en la lista', 'This conversation is no longer in the list')
          : tr('Elige una conversación', 'Choose a conversation')}</strong>
      <p>
        {missing && !loading
          ? tr('Puede ser de otros días: cambia las fechas para encontrarla.', 'It may be from other days: change the dates to find it.')
          : pending > 0
            ? tr(
                `${pending} ${pending === 1 ? 'conversación espera' : 'conversaciones esperan'} tu respuesta. Usa ↑ ↓ para recorrerlas.`,
                `${pending} ${pending === 1 ? 'conversation awaits' : 'conversations await'} your reply. Use ↑ ↓ to go through them.`,
              )
            : tr(
                'Aquí verás lo que escriben los choferes y las tiendas, con todo su contexto.',
                'Here you will see what drivers and stores write, with all its context.',
              )}
      </p>
    </div>
  )
}

/** The top of an open conversation: who it is with, its state and where to see it on the map. */
export function ConversationHead({
  name,
  source,
  subtitle,
  badge,
  monitoring,
  onBack,
}: {
  name: string
  source: InboxItem['source']
  subtitle: string
  badge?: ReactNode
  monitoring?: string
  onBack: () => void
}) {
  return (
    <header className="conversation-head">
      <button type="button" className="icon-button conversation-back" aria-label={tr('Volver a la lista', 'Back to the list')} onClick={onBack}>
        <ArrowLeft />
      </button>
      <Avatar name={name} source={source} size="lg" />
      <div className="conversation-who">
        <span className="conversation-name">
          <strong>{name}</strong>
          {badge}
        </span>
        <small>{subtitle}</small>
      </div>
      {monitoring && (
        <Link to={monitoring} className="button secondary sm conversation-link" title={tr('Ver la ruta en Monitoreo', 'See the route in Monitoring')}>
          <Activity />
          <span>{tr('Ver en Monitoreo', 'See in Monitoring')}</span>
        </Link>
      )}
    </header>
  )
}

/** What the conversation is about, kept above the messages. */
export function ContextCard({
  icon,
  title,
  facts,
  tone = 'incident',
  children,
}: {
  icon: ReactNode
  tone?: 'incident' | 'store'
  title: string
  facts: { label: string; value: ReactNode }[]
  children?: ReactNode
}) {
  return (
    <div className="conversation-context">
      <div className="conversation-context-title">
        <span className={`conversation-context-icon ${tone}`}>{icon}</span>
        <strong>{capitalize(title)}</strong>
      </div>
      {facts.length > 0 && (
        <dl className="conversation-facts">
          {facts.map((fact) => (
            <div key={fact.label}>
              <dt>{fact.label}</dt>
              <dd>{fact.value}</dd>
            </div>
          ))}
        </dl>
      )}
      {children}
    </div>
  )
}
