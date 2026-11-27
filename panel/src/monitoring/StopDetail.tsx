import { useMutation, useQuery } from '@tanstack/react-query'
import {
  ArrowRightLeft,
  Ban,
  CircleCheck,
  ClipboardCheck,
  Clock,
  MapPin,
  MessageSquareText,
  Package,
  Phone,
  ReceiptText,
  StickyNote,
  Star,
} from 'lucide-react'
import { useState } from 'react'
import { dispatch, notifications } from '../api/endpoints'
import { useOrganization, useSession } from '../api/session'
import type { RouteSummary, StopEtaView, StopView } from '../api/types'
import { Drawer } from '../components/Drawer'
import { Badge, ButtonSpinner, ErrorMessage, Spinner } from '../components/ui'
import { dateTime, duration, money, quantities } from '../lib/format'
import {
  FAILURE_REASONS,
  NOTICE_CHANNEL,
  NOTICE_KIND,
  NOTICE_STATUS,
  NOTICE_TONE,
  PAYMENT_METHODS,
  STOP_STATUS,
  STOP_TONE,
  canPlan,
} from '../lib/labels'
import { CancelDialog, ReassignDialog, useRefresh } from './RoutePanel'
import { OutcomeDialog, isOpenStop } from './OfficeClose'
import { isOpen, timeOf, windowText } from './route-stats'
import { tr } from '../lib/i18n'

export const OUTCOME = {
  DELIVERED: { label: tr('Entregado', 'Delivered'), tone: 'success' },
  PARTIALLY_DELIVERED: { label: tr('Parcial', 'Partial'), tone: 'warning' },
  REJECTED: { label: tr('Rechazado', 'Rejected'), tone: 'danger' },
} as const

/**
 * Everything about one delivery at a store, in a side panel: the times against the plan, the orders and how each
 * went, what was collected, the photos and signature, and what the customer was told.
 */
export function StopDetail({
  stop,
  route,
  eta,
  routes,
  onClose,
}: {
  stop: StopView
  route: RouteSummary
  eta: StopEtaView | undefined
  routes: RouteSummary[]
  onClose: () => void
}) {
  const session = useSession()
  const organization = useOrganization()
  const [moving, setMoving] = useState(false)
  const [cancelling, setCancelling] = useState(false)
  const [recording, setRecording] = useState(false)
  const recordable = canPlan(session.role) && route.status === 'STARTED' && isOpenStop(stop)

  const others = routes.filter((other) => other.id !== route.id && other.status !== 'COMPLETED')
  const editable = canPlan(session.role) && (stop.status === 'PENDING' || stop.status === 'SKIPPED')
  const dimensions = organization?.capacityDimensions ?? []
  return (
    <Drawer
      lead={stop.sequence}
      title={stop.customerName}
      subtitle={`${route.vehicleName} · ${tr('parada', 'stop')} ${stop.sequence}${stop.customerCode ? ` · ${stop.customerCode}` : ''}`}
      badge={<Badge tone={STOP_TONE[stop.status]}>{STOP_STATUS[stop.status]}</Badge>}
      onClose={onClose}
      footer={
        (editable || recordable) && (
          <>
            {editable && (
              <>
                <button type="button" className="secondary danger" onClick={() => setCancelling(true)}>
                  <Ban />
                  {tr('Cancelar parada', 'Cancel stop')}
                </button>
                <button
                  type="button"
                  className="secondary"
                  disabled={others.length === 0}
                  onClick={() => setMoving(true)}
                >
                  <ArrowRightLeft />
                  {tr('Mover a otra ruta', 'Move to another route')}
                </button>
              </>
            )}
            {recordable && (
              <button type="button" onClick={() => setRecording(true)}>
                <ClipboardCheck />
                {tr('Registrar resultado', 'Record outcome')}
              </button>
            )}
          </>
        )
      }
    >
      {stop.status === 'FAILED' && (
        <div className="alert alert-error">
          <strong>{FAILURE_REASONS[stop.failureReason ?? ''] ?? tr('No se entregó', 'Not delivered')}</strong>
          {stop.failureNotes && <small>{stop.failureNotes}</small>}
        </div>
      )}
      {stop.status === 'CANCELLED' && (
        <div className="alert alert-warning">
          <strong>{tr('Parada cancelada', 'Stop cancelled')}</strong>
          {stop.cancelledReason && <small>{stop.cancelledReason}</small>}
        </div>
      )}

      <Timeline stop={stop} eta={eta} />

      <section className="drawer-section">
        <h3>
          <MapPin /> {tr('Cliente', 'Customer')}
        </h3>
        <dl className="facts">
          <dt>{tr('Dirección', 'Address')}</dt>
          <dd>{stop.address ?? '—'}</dd>
          <dt>{tr('Ventana', 'Window')}</dt>
          <dd>{windowText(stop)}</dd>
          <dt>{tr('Tiempo de servicio', 'Service time')}</dt>
          <dd>{duration(stop.serviceSeconds)}</dd>
          {stop.phone && (
            <>
              <dt>{tr('Teléfono', 'Phone')}</dt>
              <dd>
                <a href={`tel:${stop.phone}`} className="row" style={{ gap: 4 }}>
                  <Phone size={14} /> {stop.phone}
                </a>
              </dd>
            </>
          )}
          {stop.accessNotes && (
            <>
              <dt>{tr('Cómo llegar', 'How to get there')}</dt>
              <dd>{stop.accessNotes}</dd>
            </>
          )}
        </dl>
      </section>

      <section className="drawer-section">
        <h3>
          <Package /> {tr('Pedidos', 'Orders')}
        </h3>
        {dimensions.length > 0 && stop.delivery?.some((value) => value > 0) && (
          <p className="muted">
            {tr('Lleva', 'Carries')} {quantities(stop.delivery, dimensions)}
          </p>
        )}
        <ul className="order-lines">
          {stop.orders.map((order) => (
            <li key={order.orderId}>
              <span className="grow">
                <strong>
                  {order.orderRef ? tr(`Pedido ${order.orderRef}`, `Order ${order.orderRef}`) : tr('Pedido sin referencia', 'Order without reference')}
                </strong>
                {order.reason && <small className="muted">{FAILURE_REASONS[order.reason] ?? order.reason}</small>}
              </span>
              {order.outcome ? (
                <Badge tone={OUTCOME[order.outcome].tone}>{OUTCOME[order.outcome].label}</Badge>
              ) : (
                <Badge>{isOpen(stop) ? tr('Por entregar', 'To deliver') : tr('Sin marcar', 'Not marked')}</Badge>
              )}
            </li>
          ))}
        </ul>
        {stop.notes?.length > 0 && (
          <p className="note">
            <StickyNote size={14} /> {stop.notes.join(' · ')}
          </p>
        )}
      </section>

      <Delivery stop={stop} currency={route.currency} />
      <Notices stop={stop} />
    {moving && <ReassignDialog stop={stop} from={route} routes={others} onClose={() => setMoving(false)} />}
    {cancelling && (
      <CancelDialog
        stop={stop}
        onClose={() => {
          setCancelling(false)
        }}
      />
    )}
    {recording && <OutcomeDialog stop={stop} onClose={() => setRecording(false)} />}
    </Drawer>
  )
}

function minutesBetween(from: string | null, to: string | null | undefined): number | null {
  return from && to ? Math.round((new Date(to).getTime() - new Date(from).getTime()) / 60_000) : null
}

/** Planned, estimated or actual arrival, and departure, as a short timeline. */
export function Timeline({ stop, eta }: { stop: StopView; eta: StopEtaView | undefined }) {
  const arrivedOff = minutesBetween(stop.plannedArrival, stop.arrivedAt)
  const etaOff = minutesBetween(stop.plannedArrival, eta?.eta)
  const steps = [
    { label: tr('Planeada', 'Planned'), time: timeOf(stop.plannedArrival), state: 'done', note: null as string | null },
    isOpen(stop) && eta?.eta
      ? {
          label: tr('Estimada', 'Estimated'),
          time: timeOf(eta.eta),
          state: eta.late ? 'late' : 'current',
          note: etaOff !== null && Math.abs(etaOff) >= 5 ? `${etaOff > 0 ? '+' : ''}${etaOff} min` : null,
        }
      : {
          label: tr('Llegó', 'Arrived'),
          time: timeOf(stop.arrivedAt),
          state: stop.arrivedAt ? (arrivedOff !== null && arrivedOff > 10 ? 'late' : 'done') : 'todo',
          note: arrivedOff !== null && Math.abs(arrivedOff) >= 5 ? `${arrivedOff > 0 ? '+' : ''}${arrivedOff} min` : null,
        },
    {
      label: stop.status === 'FAILED' ? tr('Cerró sin entregar', 'Closed without delivering') : tr('Entregada', 'Delivered'),
      time: timeOf(stop.completedAt),
      state: stop.completedAt ? (stop.status === 'FAILED' ? 'late' : 'done') : 'todo',
      note:
        stop.arrivedAt && stop.completedAt
          ? tr(
              `${minutesBetween(stop.arrivedAt, stop.completedAt)} min en el cliente`,
              `${minutesBetween(stop.arrivedAt, stop.completedAt)} min at the customer`,
            )
          : null,
    },
  ]
  return (
    <ol className="timeline">
      {steps.map((step) => (
        <li key={step.label} className={step.state}>
          <span className="timeline-dot" aria-hidden />
          <small>{step.label}</small>
          <strong>{step.time}</strong>
          {step.note && <small className={step.state === 'late' ? 'text-danger' : 'muted'}>{step.note}</small>}
        </li>
      ))}
    </ol>
  )
}

/** The proof of delivery: who received, what was paid, photos and signature. */
export function Delivery({ stop, currency }: { stop: StopView; currency: string }) {
  const session = useSession()
  const refresh = useRefresh()
  const [zoom, setZoom] = useState<string | null>(null)
  const proof = useQuery({
    queryKey: ['proof', stop.id, stop.version],
    queryFn: () => dispatch.proof(stop.id),
    enabled: Boolean(stop.proof),
    staleTime: 5 * 60_000,
  })
  const review = useMutation({ mutationFn: () => dispatch.reviewProof(stop.id), onSuccess: refresh })
  const summary = stop.proof
  return (
    <section className="drawer-section">
      <h3>
        <ReceiptText /> {tr('Entrega', 'Delivery')}
      </h3>
      {!summary ? (
        <p className="muted">
          {isOpen(stop)
            ? tr(
                'Aún no se entrega. Aquí verás la firma, las fotos y el cobro.',
                'Not delivered yet. The signature, photos and payment will show here.',
              )
            : tr('Sin comprobante registrado.', 'No proof recorded.')}
        </p>
      ) : (
        <>
          <div className="money-row">
            <div>
              <small>{tr('Por cobrar', 'To collect')}</small>
              <strong>{money(stop.amountDueCents, currency)}</strong>
            </div>
            <div>
              <small>
                {tr('Cobrado', 'Collected')}
                {summary.paymentMethod ? ` · ${PAYMENT_METHODS[summary.paymentMethod] ?? summary.paymentMethod}` : ''}
              </small>
              <strong className={summary.amountCollectedCents < stop.amountDueCents ? 'text-warning' : 'text-success'}>
                {money(summary.amountCollectedCents, currency)}
              </strong>
            </div>
          </div>
          <dl className="facts">
            <dt>{tr('Registrada', 'Recorded')}</dt>
            <dd>{dateTime(summary.recordedAt)}</dd>
            <dt>{tr('Recibió', 'Received by')}</dt>
            <dd>{summary.receivedBy ?? '—'}</dd>
            <dt>{tr('Envases devueltos', 'Returned containers')}</dt>
            <dd>{summary.returnedContainers}</dd>
            <dt>{tr('Distancia al cliente', 'Distance to the customer')}</dt>
            <dd>
              {summary.distanceToCustomerMeters === null ? '—' : `${summary.distanceToCustomerMeters} m`}
              {summary.outsideGeofence && (
                <>
                  {' '}
                  <Badge tone="warning">{tr('Fuera de zona', 'Outside the zone')}</Badge>
                </>
              )}
            </dd>
          </dl>
          {proof.isPending && summary.photos + (summary.signed ? 1 : 0) > 0 ? (
            <Spinner label={tr('Cargando fotos…', 'Loading photos…')} />
          ) : (
            <div className="proof-gallery">
              {proof.data?.photoUrls.map((url, index) => (
                <button
                  key={url}
                  type="button"
                  className="proof-thumb"
                  onClick={() => setZoom(url)}
                  aria-label={tr(`Ver foto ${index + 1}`, `See photo ${index + 1}`)}
                >
                  <img src={url} alt="" />
                </button>
              ))}
              {proof.data?.signatureUrl && (
                <figure className="proof-signature">
                  <img src={proof.data.signatureUrl} alt={tr('Firma', 'Signature')} />
                  <figcaption>{tr('Firma', 'Signature')}</figcaption>
                </figure>
              )}
              {summary.photos === 0 && !summary.signed && <p className="muted">{tr('Sin fotos ni firma.', 'No photos or signature.')}</p>}
            </div>
          )}
          <ErrorMessage error={proof.error ?? review.error} />
          {summary.outsideGeofence && !summary.reviewedAt && canPlan(session.role) && (
            <button type="button" className="secondary" disabled={review.isPending} onClick={() => review.mutate()}>
              {review.isPending ? <ButtonSpinner /> : <CircleCheck />}
              {tr('Marcar como revisada', 'Mark as reviewed')}
            </button>
          )}
        </>
      )}
      {zoom && (
        <button type="button" className="lightbox" onClick={() => setZoom(null)} aria-label={tr('Cerrar foto', 'Close photo')}>
          <img src={zoom} alt={tr('Foto de la entrega', 'Delivery photo')} />
        </button>
      )}
    </section>
  )
}

/** What the customer was told about this stop, and how they rated it. */
function Notices({ stop }: { stop: StopView }) {
  const notices = useQuery({ queryKey: ['stop-notices', stop.id], queryFn: () => notifications.stop(stop.id) })
  return (
    <section className="drawer-section">
      <h3>
        <MessageSquareText /> {tr('Avisos al cliente', 'Customer notices')}
      </h3>
      {notices.isPending ? (
        <Spinner />
      ) : notices.data && notices.data.notices.length === 0 ? (
        <p className="muted">
          {tr(
            'Sin avisos: el cliente no tiene correo capturado o la ruta aún no sale.',
            'No notices: the customer has no email on file or the route has not left yet.',
          )}
        </p>
      ) : (
        <ul className="notice-lines">
          {notices.data?.notices.map((notice) => (
            <li key={notice.id}>
              <Clock size={14} className="muted" />
              <span className="grow">
                <strong>{NOTICE_KIND[notice.kind]?.label ?? notice.kind}</strong>
                <small className="muted">
                  {NOTICE_CHANNEL[notice.channel as keyof typeof NOTICE_CHANNEL] ?? notice.channel} · {notice.recipient} ·{' '}
                  {timeOf(notice.sentAt ?? notice.createdAt)}
                </small>
              </span>
              <Badge tone={NOTICE_TONE[notice.status as keyof typeof NOTICE_TONE]}>
                {NOTICE_STATUS[notice.status as keyof typeof NOTICE_STATUS] ?? notice.status}
              </Badge>
            </li>
          ))}
        </ul>
      )}
      {notices.data?.rating && (
        <div className="rating-line">
          <span className="stars" aria-label={tr(`${notices.data.rating.score} de 5`, `${notices.data.rating.score} of 5`)}>
            {[1, 2, 3, 4, 5].map((value) => (
              <Star key={value} size={16} className={value <= notices.data!.rating!.score ? 'on' : ''} />
            ))}
          </span>
          {notices.data.rating.comment && <q>{notices.data.rating.comment}</q>}
        </div>
      )}
      <ErrorMessage error={notices.error} />
    </section>
  )
}
