import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRightLeft, Ban, Camera, CircleCheck, ClipboardCheck, Maximize2, MessageSquareText, X } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { dispatch, notifications } from '../api/endpoints'
import { useSession } from '../api/session'
import type { RouteDetail, RouteSummary, RouteTracking, StopView } from '../api/types'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, Empty, ErrorMessage, Field, Modal, Spinner } from '../components/ui'
import { NoticeTable, RatingList } from '../notifications/NotificationsPage'
import { breakLabel, breakTotal, dateTime, money } from '../lib/format'
import { ChangesBadge } from './ChangesBadge'
import { FAILURE_REASONS, PAYMENT_METHODS, ROUTE_STATUS, ROUTE_TONE, STOP_STATUS, STOP_TONE, canPlan } from '../lib/labels'
import { StopDetail } from './StopDetail'
import { RedistributeButton } from './RedistributeDialog'
import { ReoptimizeRouteButton } from './ReoptimizeDialog'
import { CloseRouteButton, OutcomeDialog, isOpenStop } from './OfficeClose'
import { locale, tr } from '../lib/i18n'
import './route-panel.css'

function timeOf(iso: string | null | undefined): string {
  return iso ? new Date(iso).toLocaleTimeString(locale, { hour: '2-digit', minute: '2-digit' }) : '—'
}

// Minutes the actual time is off the plan; positive is late
function drift(planned: string | null, actual: string | null): number | null {
  if (!planned || !actual) {
    return null
  }
  return Math.round((new Date(actual).getTime() - new Date(planned).getTime()) / 60_000)
}

function Drift({ minutes }: { minutes: number | null }) {
  if (minutes === null || Math.abs(minutes) < 5) {
    return null
  }
  return <small className={minutes > 0 ? 'text-danger' : 'muted'}>{minutes > 0 ? `+${minutes}` : minutes} min</small>
}

const OPEN = new Set(['PENDING', 'ARRIVED', 'SKIPPED'])

/**
 * One route stop by stop: planned against actual, the live estimate for what is left, the proofs, and moving or
 * cancelling stops nobody reached yet. A row opens everything about that stop.
 */
export function RoutePanel({
  detail,
  trace,
  routes,
  onClose,
}: {
  detail: RouteDetail
  trace: RouteTracking | undefined
  routes: RouteSummary[]
  onClose: () => void
}) {
  const session = useSession()
  const route = detail.summary
  const etas = new Map((trace?.stops ?? []).map((stop) => [stop.stopId, stop]))
  const [proofOf, setProofOf] = useState<StopView | null>(null)
  const [moving, setMoving] = useState<StopView | null>(null)
  const [cancelling, setCancelling] = useState<StopView | null>(null)
  const [noticesOf, setNoticesOf] = useState<StopView | null>(null)
  const [recording, setRecording] = useState<StopView | null>(null)
  // By id, so the open detail follows the stop as the route refreshes
  const [detailOf, setDetailOf] = useState<string | null>(null)
  const detailStop = detail.stops.find((stop) => stop.id === detailOf)
  const others = routes.filter((other) => other.id !== route.id && other.status !== 'COMPLETED')

  return (
    <section className="card route-panel">
      <header className="page-header">
        <div>
          <h2>
            {route.vehicleName} · {route.driverName ?? tr('Sin chofer', 'No driver')}
          </h2>
          <p className="muted">
            {tr('Salida planeada', 'Planned start')} {timeOf(route.plannedStart)}
            {route.startedAt && ` · ${tr('salió', 'left')} ${timeOf(route.startedAt)}`}
            {route.completedAt && ` · ${tr('terminó', 'finished')} ${timeOf(route.completedAt)}`}
            {route.breakSeconds > 0 && ` · ${tr(`${breakTotal(route.breakSeconds)} de descanso`, `${breakTotal(route.breakSeconds)} of break`)}`}
          </p>
        </div>
        <div className="actions">
          <Badge tone={ROUTE_TONE[route.status]}>{ROUTE_STATUS[route.status]}</Badge>
          {route.onBreakSince && <Badge tone="info">{breakLabel(route)}</Badge>}
          <ChangesBadge route={route} />
          <ReoptimizeRouteButton route={route} />
          <RedistributeButton route={route} />
          <CloseRouteButton route={route} />
          <Link to={`/monitoreo/rutas/${route.id}`} className="button">
            <Maximize2 />
            {tr('Abrir ruta completa', 'Open full route')}
          </Link>
          <button type="button" className="icon-button" onClick={onClose} aria-label={tr('Cerrar ruta', 'Close route')}>
            <X />
          </button>
        </div>
      </header>
      <div className="table-scroll">
        <table className="data-table">
          <thead>
            <tr>
              <th>#</th>
              <th>{tr('Cliente', 'Customer')}</th>
              <th>{tr('Estado', 'Status')}</th>
              <th>{tr('Planeada', 'Planned')}</th>
              <th>{tr('Estimada', 'Estimated')}</th>
              <th>{tr('Llegó', 'Arrived')}</th>
              <th>{tr('Cerró', 'Closed')}</th>
              <th>{tr('Evidencia', 'Proof')}</th>
              <th>{tr('Cliente', 'Customer')}</th>
              {canPlan(session.role) && <th />}
            </tr>
          </thead>
          <tbody>
            {detail.stops.map((stop) => {
              const eta = etas.get(stop.id)
              const open = OPEN.has(stop.status)
              return (
                <tr
                  key={stop.id}
                  className={stop.status === 'CANCELLED' ? 'clickable muted' : 'clickable'}
                  onClick={() => setDetailOf(stop.id)}
                >
                  <td className="num muted">{stop.sequence}</td>
                  <td>
                    {/* The row opens the stop; the button lets the keyboard reach it */}
                    <button type="button" className="link-plain">
                      {stop.customerName}
                    </button>
                    <span className="cell-sub">{stop.orders.map((order) => order.orderRef ?? '—').join(', ')}</span>
                  </td>
                  <td>
                    <Badge tone={STOP_TONE[stop.status]}>{STOP_STATUS[stop.status]}</Badge>
                    {stop.failureReason && (
                      <>
                        <br />
                        <small>{FAILURE_REASONS[stop.failureReason] ?? stop.failureReason}</small>
                      </>
                    )}
                    {stop.cancelledReason && (
                      <>
                        <br />
                        <small>{stop.cancelledReason}</small>
                      </>
                    )}
                  </td>
                  <td>{timeOf(stop.plannedArrival)}</td>
                  <td>
                    {open && eta?.eta ? (
                      <span className={eta.late ? 'text-danger' : ''}>
                        {timeOf(eta.eta)} {eta.late && tr('(tarde)', '(late)')}
                        <br />
                        <Drift minutes={drift(stop.plannedArrival, eta.eta)} />
                      </span>
                    ) : (
                      '—'
                    )}
                  </td>
                  <td>
                    {timeOf(stop.arrivedAt)}
                    <br />
                    <Drift minutes={drift(stop.plannedArrival, stop.arrivedAt)} />
                  </td>
                  <td>{timeOf(stop.completedAt)}</td>
                  <td>
                    {stop.proof ? (
                      <button
                        type="button"
                        className="link"
                        onClick={(event) => {
                          event.stopPropagation()
                          setProofOf(stop)
                        }}
                      >
                        <Camera />
                        {tr(`${stop.proof.photos} foto(s)`, `${stop.proof.photos} photo(s)`)}
                        {stop.proof.signed ? tr(' · firma', ' · signature') : ''}
                      </button>
                    ) : (
                      '—'
                    )}
                    {stop.proof?.outsideGeofence && !stop.proof.reviewedAt && (
                      <>
                        <br />
                        <Badge tone="warning">{tr('Fuera de zona', 'Outside the zone')}</Badge>
                      </>
                    )}
                  </td>
                  <td>
                    <button
                      type="button"
                      className="link"
                      onClick={(event) => {
                        event.stopPropagation()
                        setNoticesOf(stop)
                      }}
                    >
                      <MessageSquareText />
                      {tr('Avisos', 'Notices')}
                    </button>
                  </td>
                  {canPlan(session.role) && (
                    <td className="row-actions" onClick={(event) => event.stopPropagation()}>
                      {route.status === 'STARTED' && isOpenStop(stop) && (
                        <button
                          type="button"
                          className="secondary sm"
                          title={tr('Registrar cómo fue, por el chofer', 'Record how it went, on behalf of the driver')}
                          onClick={() => setRecording(stop)}
                        >
                          <ClipboardCheck />
                          {tr('Registrar', 'Record')}
                        </button>
                      )}
                      {stop.status === 'PENDING' || stop.status === 'SKIPPED' ? (
                        <>
                          <button
                            type="button"
                            className="secondary sm"
                            disabled={others.length === 0}
                            onClick={() => setMoving(stop)}
                          >
                            <ArrowRightLeft />
                            {tr('Mover', 'Move')}
                          </button>
                          <button type="button" className="secondary sm danger" onClick={() => setCancelling(stop)}>
                            <Ban />
                            {tr('Cancelar', 'Cancel')}
                          </button>
                        </>
                      ) : null}
                    </td>
                  )}
                </tr>
              )
            })}
          </tbody>
        </table>
      </div>
      {proofOf && <ProofDialog stop={proofOf} currency={route.currency} onClose={() => setProofOf(null)} />}
      {moving && <ReassignDialog stop={moving} from={route} routes={others} onClose={() => setMoving(null)} />}
      {cancelling && <CancelDialog stop={cancelling} onClose={() => setCancelling(null)} />}
      {noticesOf && <NoticesDialog stop={noticesOf} onClose={() => setNoticesOf(null)} />}
      {recording && <OutcomeDialog stop={recording} onClose={() => setRecording(null)} />}
      {detailStop && (
        <StopDetail
          stop={detailStop}
          route={route}
          eta={etas.get(detailStop.id)}
          routes={routes}
          onClose={() => setDetailOf(null)}
        />
      )}
    </section>
  )
}

export function useRefresh() {
  const queryClient = useQueryClient()
  return () => {
    void queryClient.invalidateQueries({ queryKey: ['routes'] })
    void queryClient.invalidateQueries({ queryKey: ['route'] })
    void queryClient.invalidateQueries({ queryKey: ['tracking-route'] })
  }
}

export function ProofDialog({ stop, currency, onClose }: { stop: StopView; currency: string; onClose: () => void }) {
  const session = useSession()
  const refresh = useRefresh()
  const proof = useQuery({ queryKey: ['proof', stop.id], queryFn: () => dispatch.proof(stop.id), staleTime: 0 })
  const review = useMutation({ mutationFn: () => dispatch.reviewProof(stop.id), onSuccess: refresh })
  const summary = proof.data?.summary
  return (
    <Modal title={`${tr('Evidencia', 'Proof')} · ${stop.customerName}`} icon={Camera} onClose={onClose} wide>
      {proof.isPending ? (
        <Spinner />
      ) : (
        <div className="stack">
          <ErrorMessage error={proof.error} />
          {summary && (
            <dl className="facts">
              <dt>{tr('Registrada', 'Recorded')}</dt>
              <dd>{dateTime(summary.recordedAt)}</dd>
              <dt>{tr('Recibió', 'Received by')}</dt>
              <dd>{summary.receivedBy ?? '—'}</dd>
              {summary.paymentMethod && (
                <>
                  <dt>{tr('Cobro', 'Payment')}</dt>
                  <dd>
                    {money(summary.amountCollectedCents, currency)} · {PAYMENT_METHODS[summary.paymentMethod] ?? summary.paymentMethod}
                  </dd>
                </>
              )}
              <dt>{tr('Envases devueltos', 'Returned containers')}</dt>
              <dd>{summary.returnedContainers}</dd>
              <dt>{tr('Distancia al cliente', 'Distance to the customer')}</dt>
              <dd>
                {summary.distanceToCustomerMeters === null ? '—' : `${summary.distanceToCustomerMeters} m`}
                {summary.outsideGeofence && tr(' (fuera de la zona)', ' (outside the zone)')}
              </dd>
            </dl>
          )}
          <div className="proof-images">
            {proof.data?.photoUrls.map((url) => (
              <a key={url} href={url} target="_blank" rel="noreferrer">
                <img src={url} alt={tr('Foto de la entrega', 'Delivery photo')} />
              </a>
            ))}
            {proof.data?.signatureUrl && (
              <img src={proof.data.signatureUrl} alt={tr('Firma', 'Signature')} className="signature-image" />
            )}
          </div>
          {summary?.outsideGeofence && !summary.reviewedAt && canPlan(session.role) && (
            <div className="actions">
              <ErrorMessage error={review.error} />
              <button type="button" disabled={review.isPending} onClick={() => review.mutate()}>
                {review.isPending ? <ButtonSpinner /> : <CircleCheck />}
                {tr('Marcar como revisada', 'Mark as reviewed')}
              </button>
            </div>
          )}
        </div>
      )}
    </Modal>
  )
}

export function ReassignDialog({
  stop,
  from,
  routes,
  onClose,
}: {
  stop: StopView
  from: RouteSummary
  routes: RouteSummary[]
  onClose: () => void
}) {
  const refresh = useRefresh()
  const toast = useToast()
  const [target, setTarget] = useState(routes[0]?.id ?? '')
  const move = useMutation({
    mutationFn: () => dispatch.reassign(stop.id, target),
    onSuccess: () => {
      toast.success(tr(`${stop.customerName} se movió de ruta`, `${stop.customerName} moved to another route`))
      refresh()
      onClose()
    },
  })
  return (
    <Modal title={tr(`Mover ${stop.customerName}`, `Move ${stop.customerName}`)} icon={ArrowRightLeft} onClose={onClose}>
      <div className="stack">
        <p className="muted">
          {tr(
            `Sale de la ruta de ${from.vehicleName} y queda al final de la elegida. Si el chofer ya iba en camino, su teléfono la quita en cuanto sincroniza.`,
            `It leaves ${from.vehicleName}’s route and goes to the end of the chosen one. If the driver was already on the way, their phone drops it as soon as it syncs.`,
          )}
        </p>
        <Field label={tr('Nueva ruta', 'New route')}>
          <select value={target} onChange={(event) => setTarget(event.target.value)}>
            {routes.map((route) => (
              <option key={route.id} value={route.id}>
                {route.vehicleName} · {route.driverName ?? tr('sin chofer', 'no driver')} · {ROUTE_STATUS[route.status]}
              </option>
            ))}
          </select>
        </Field>
        <ErrorMessage error={move.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="button" disabled={!target || move.isPending} onClick={() => move.mutate()}>
            {move.isPending ? <ButtonSpinner /> : <ArrowRightLeft />}
            {tr('Mover parada', 'Move stop')}
          </button>
        </div>
      </div>
    </Modal>
  )
}

export function CancelDialog({ stop, onClose }: { stop: StopView; onClose: () => void }) {
  const refresh = useRefresh()
  const toast = useToast()
  const [reason, setReason] = useState('')
  const cancel = useMutation({
    mutationFn: () => dispatch.cancel(stop.id, reason.trim() || null),
    onSuccess: () => {
      toast.success(tr(`Parada de ${stop.customerName} cancelada`, `${stop.customerName}’s stop cancelled`))
      refresh()
      onClose()
    },
  })
  return (
    <Modal title={tr(`Cancelar ${stop.customerName}`, `Cancel ${stop.customerName}`)} icon={Ban} tone="danger" onClose={onClose}>
      <div className="stack">
        <p className="muted">
          {tr(
            'La parada sale de la ruta; sus pedidos se pueden reprogramar desde Pedidos.',
            'The stop leaves the route; its orders can be rescheduled from Orders.',
          )}
        </p>
        <Field label={tr('Motivo', 'Reason')}>
          <input value={reason} onChange={(event) => setReason(event.target.value)} maxLength={500} />
        </Field>
        <ErrorMessage error={cancel.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Volver', 'Back')}
          </button>
          <button type="button" className="danger" disabled={cancel.isPending} onClick={() => cancel.mutate()}>
            {cancel.isPending && <ButtonSpinner />}
            {tr('Cancelar parada', 'Cancel stop')}
          </button>
        </div>
      </div>
    </Modal>
  )
}

export function NoticesDialog({ stop, onClose }: { stop: StopView; onClose: () => void }) {
  const notices = useQuery({ queryKey: ['stop-notices', stop.id], queryFn: () => notifications.stop(stop.id), staleTime: 0 })
  return (
    <Modal
      title={`${tr('Avisos', 'Notices')} · ${stop.customerName}`}
      description={tr(
        'Lo que se le envió al cliente sobre esta parada y su calificación.',
        'What was sent to the customer about this stop, and their rating.',
      )}
      icon={MessageSquareText}
      onClose={onClose}
      wide
    >
      {notices.isPending ? (
        <Spinner />
      ) : (
        <div className="stack">
          <ErrorMessage error={notices.error} />
          {notices.data && notices.data.notices.length === 0 ? (
            <Empty icon={MessageSquareText}>
              {tr(
                'Sin avisos: el cliente no tiene WhatsApp ni correo capturado, o la ruta aún no sale.',
                'No notices: the customer has no WhatsApp or email on file, or the route has not left yet.',
              )}
            </Empty>
          ) : (
            notices.data && <NoticeTable notices={notices.data.notices} showCustomer={false} />
          )}
          {notices.data?.rating && <RatingList ratings={[notices.data.rating]} />}
        </div>
      )}
    </Modal>
  )
}
