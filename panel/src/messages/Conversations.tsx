import { useMutation, useQueryClient } from '@tanstack/react-query'
import { CalendarClock, Camera, Check, Store, TriangleAlert } from 'lucide-react'
import { alerts } from '../api/endpoints'
import type { CustomerRequestView, DriverChatInboxItem, IncidentInboxItem } from '../api/types'
import { MAX_REPLY, useCustomerReply } from '../components/CustomerReply'
import { Badge, ButtonSpinner, ErrorMessage } from '../components/ui'
import { longDate, relativeDay, shortDate, timeOfDay, today } from '../lib/format'
import { CUSTOMER_REQUEST, INCIDENT_KINDS } from '../lib/labels'
import { tr } from '../lib/i18n'
import { IncidentThread } from '../monitoring/IncidentThread'
import { ChatClosed, ChatComposer, ChatView } from './ChatView'
import { ContextCard, ConversationHead, monitoringLink } from './ConversationParts'
import { DriverChatThread } from './DriverChatThread'
import { capitalize, describeRequest } from './inbox'

export function IncidentConversation({
  item,
  canWrite,
  onBack,
}: {
  item: IncidentInboxItem
  canWrite: boolean
  onBack: () => void
}) {
  const { incident } = item
  const driver = item.driverName ?? tr('Chofer', 'Driver')
  const facts = [
    { label: tr('Reportado', 'Reported'), value: `${relativeDay(item.serviceDate) ?? shortDate(item.serviceDate)}, ${timeOfDay(incident.reportedAt)}` },
    ...(item.customerName ? [{ label: tr('Tienda', 'Store'), value: item.customerName }] : []),
    ...(incident.photos > 0
      ? [
          {
            label: tr('Fotos', 'Photos'),
            value: (
              <span className="conversation-photos">
                <Camera />
                {incident.photos}
              </span>
            ),
          },
        ]
      : []),
  ]
  return (
    <div className="conversation">
      <ConversationHead
        name={driver}
        source="driver"
        subtitle={`${item.vehicleName} · ${longDate(item.serviceDate)}`}
        badge={
          incident.status === 'OPEN' ? (
            <Badge tone="warning">{tr('Abierto', 'Open')}</Badge>
          ) : (
            <Badge tone="success">{tr('Atendido', 'Handled')}</Badge>
          )
        }
        monitoring={monitoringLink(item.serviceDate, incident.routeId)}
        onBack={onBack}
      />
      <ContextCard icon={<TriangleAlert />} title={INCIDENT_KINDS[incident.kind] ?? incident.kind} facts={facts}>
        {incident.description && <p className="conversation-quote">{incident.description}</p>}
        {incident.resolution && (
          <p className="conversation-resolution">
            <Check />
            <span>
              <strong>{tr('Cómo se atendió:', 'How it was handled:')}</strong> {incident.resolution}
            </span>
          </p>
        )}
      </ContextCard>
      <IncidentThread
        incidentId={incident.id}
        canWrite={canWrite}
        driverName={item.driverName}
        readOnlyNote={tr('Tu rol solo permite leer las conversaciones.', 'Your role can only read conversations.')}
        fill
      />
    </div>
  )
}

export function DriverChatConversation({
  item,
  canWrite,
  onBack,
}: {
  item: DriverChatInboxItem
  canWrite: boolean
  onBack: () => void
}) {
  const isToday = item.serviceDate === today()
  return (
    <div className="conversation">
      <ConversationHead
        name={item.driverName}
        source="chat"
        subtitle={`${tr('Conversación general', 'General conversation')}${item.vehicleName ? ` · ${item.vehicleName}` : ''} · ${longDate(item.serviceDate)}`}
        badge={item.pending ? <Badge tone="warning">{tr('Sin responder', 'Unanswered')}</Badge> : undefined}
        onBack={onBack}
      />
      <DriverChatThread
        driverId={item.driverId}
        serviceDate={item.serviceDate}
        canWrite={canWrite && isToday}
        readOnlyNote={
          !canWrite
            ? tr('Tu rol solo permite leer las conversaciones.', 'Your role can only read conversations.')
            : tr(
                'Es de un día anterior: para escribirle, usa la conversación de hoy.',
                'It is from an earlier day: to write to them, use today’s conversation.',
              )
        }
        fill
      />
    </div>
  )
}

export function StoreConversation({
  item,
  canWrite,
  onBack,
}: {
  item: CustomerRequestView
  canWrite: boolean
  onBack: () => void
}) {
  const queryClient = useQueryClient()
  const reply = useCustomerReply(item.id)
  const seen = useMutation({
    mutationFn: () => alerts.acknowledge(item.alertId!),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['customer-requests'] })
      void queryClient.invalidateQueries({ queryKey: ['alerts'] })
    },
  })
  const name = item.customerName ?? tr('Cliente', 'Customer')
  const facts = [
    { label: tr('Entrega', 'Delivery'), value: relativeDay(item.serviceDate) ?? shortDate(item.serviceDate) },
    ...(item.vehicleName ? [{ label: tr('Camión', 'Truck'), value: item.vehicleName }] : []),
    ...(item.kind === 'RESCHEDULE' && item.preferredDate
      ? [{ label: tr('Prefiere', 'Prefers'), value: longDate(item.preferredDate) }]
      : []),
  ]
  const messages = [
    {
      id: `${item.id}-request`,
      mine: false,
      author: name,
      body: item.message ?? describeRequest(item),
      at: item.createdAt,
      note:
        item.message && item.kind === 'RESCHEDULE' && item.preferredDate
          ? tr(`Prefiere recibir el ${longDate(item.preferredDate)}`, `Prefers delivery on ${longDate(item.preferredDate)}`)
          : undefined,
    },
    ...(item.reply && item.repliedAt
      ? [{ id: `${item.id}-reply`, mine: true, author: tr('Oficina', 'Office'), body: item.reply, at: item.repliedAt }]
      : []),
  ]
  return (
    <div className="conversation">
      <ConversationHead
        name={name}
        source="store"
        subtitle={`${capitalize(CUSTOMER_REQUEST[item.kind])} · ${tr('entrega del', 'delivery on')} ${longDate(item.serviceDate)}`}
        badge={
          item.pending ? (
            <Badge tone="warning">{tr('Sin responder', 'Unanswered')}</Badge>
          ) : (
            <Badge tone="success">{tr('Respondido', 'Answered')}</Badge>
          )
        }
        monitoring={monitoringLink(item.serviceDate, item.routeId)}
        onBack={onBack}
      />
      <ContextCard
        icon={item.kind === 'RESCHEDULE' ? <CalendarClock /> : <Store />}
        title={CUSTOMER_REQUEST[item.kind]}
        facts={facts}
        tone="store"
      >
        {!item.reply && canWrite && item.alertId && !item.seenAt && (
          <div className="conversation-context-actions">
            <ErrorMessage error={seen.error} />
            <button type="button" className="ghost sm" disabled={seen.isPending} onClick={() => seen.mutate()}>
              {seen.isPending ? <ButtonSpinner /> : <Check />}
              {tr('Marcar alerta como vista', 'Mark alert as seen')}
            </button>
          </div>
        )}
        {!item.reply && item.seenAt && (
          <small className="muted">
            {tr('Alerta vista; sigue sin responder hasta que le contestes.', 'Alert seen; it stays unanswered until you reply.')}
          </small>
        )}
      </ContextCard>
      <ChatView
        fill
        messages={messages}
        empty={tr('Sin mensaje.', 'No message.')}
        composer={
          item.reply ? (
            <ChatClosed>
              {tr(
                'Ya respondiste a esta tienda; a cada reporte se le responde una sola vez.',
                'You already replied to this store; each report gets a single reply.',
              )}
            </ChatClosed>
          ) : canWrite ? (
            <ChatComposer
              placeholder={tr(`Responde a ${name}…`, `Reply to ${name}…`)}
              maxLength={MAX_REPLY}
              hint={tr('Le llega por WhatsApp o correo y la ve en su página · se responde una sola vez', 'It reaches them by WhatsApp or email and shows on their page · only one reply')}
              sending={reply.isPending}
              error={reply.error}
              onSend={(body) => reply.mutateAsync(body)}
            />
          ) : (
            <ChatClosed>{tr('Tu rol solo permite leer las conversaciones.', 'Your role can only read conversations.')}</ChatClosed>
          )
        }
      />
    </div>
  )
}
