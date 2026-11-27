import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ClipboardCheck, Flag, PackageCheck, PackageX } from 'lucide-react'
import { useState } from 'react'
import { Link } from 'react-router'
import { dispatch } from '../api/endpoints'
import { useSession } from '../api/session'
import type { RouteSummary, StopView } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field, Modal } from '../components/ui'
import { longDate, today } from '../lib/format'
import { FAILURE_REASONS, canPlan } from '../lib/labels'
import { tr } from '../lib/i18n'

/** Stops the office can still close for the driver. */
export function isOpenStop(stop: StopView): boolean {
  return stop.status === 'PENDING' || stop.status === 'ARRIVED' || stop.status === 'SKIPPED'
}

function useDispatchRefresh() {
  const queryClient = useQueryClient()
  return () => {
    for (const key of ['routes', 'route', 'tracking-route', 'unfinished-routes', 'orders', 'alerts']) {
      void queryClient.invalidateQueries({ queryKey: [key] })
    }
  }
}

function ReasonSelect({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  return (
    <select value={value} onChange={(event) => onChange(event.target.value)}>
      {Object.entries(FAILURE_REASONS).map(([code, label]) => (
        <option key={code} value={code}>
          {label}
        </option>
      ))}
    </select>
  )
}

/**
 * Finishes a route the driver left open, from the office: a past day still "on the street", a phone that broke. Each
 * stop still to visit closes as not delivered, so its orders can be moved to another day from Orders.
 */
export function CloseRouteDialog({ route, onClose }: { route: RouteSummary; onClose: () => void }) {
  const toast = useToast()
  const refresh = useDispatchRefresh()
  const [reason, setReason] = useState('OUT_OF_TIME')
  const [notes, setNotes] = useState('')
  const close = useMutation({
    mutationFn: () => dispatch.closeRoute(route.id, reason, notes.trim() || null),
    onSuccess: (closed) => {
      toast.success(
        tr(`Ruta de ${route.vehicleName} terminada`, `${route.vehicleName}’s route finished`),
        closed.stopsFailed > 0
          ? tr(
              `${closed.stopsFailed} parada(s) quedaron como no entregadas; reprograma sus pedidos desde Pedidos.`,
              `${closed.stopsFailed} stop(s) were left as not delivered; reschedule their orders from Orders.`,
            )
          : undefined,
      )
      refresh()
      onClose()
    },
  })
  return (
    <Modal
      title={tr(`Terminar la ruta de ${route.vehicleName}`, `Finish ${route.vehicleName}’s route`)}
      description={`${longDate(route.serviceDate)} · ${route.driverName ?? tr('Sin chofer', 'No driver')}`}
      icon={Flag}
      onClose={onClose}
    >
      <div className="stack">
        <p>
          {route.stopsOpen > 0 ? (
            <>
              {tr('Quedan', 'There are')} <strong>{route.stopsOpen}</strong> {tr('parada(s) sin cerrar. Se marcarán como', 'stop(s) still open. They will be marked as')}{' '}
              <strong>{tr('no entregadas', 'not delivered')}</strong>{' '}
              {tr(
                'con este motivo y sus pedidos quedarán listos para reprogramar. Si alguna sí se entregó, regístrala antes desde la ruta.',
                'with this reason and their orders will be ready to reschedule. If any was delivered, record it first from the route.',
              )}
            </>
          ) : (
            tr('Todas las paradas están cerradas; la ruta solo queda como terminada.', 'Every stop is closed; the route is just marked as finished.')
          )}
        </p>
        {route.stopsOpen > 0 && (
          <Field label={tr('Motivo para las paradas sin cerrar', 'Reason for the open stops')}>
            <ReasonSelect value={reason} onChange={setReason} />
          </Field>
        )}
        <Field label={tr('Nota (opcional)', 'Note (optional)')}>
          <input maxLength={300} value={notes} onChange={(event) => setNotes(event.target.value)} />
        </Field>
        <ErrorMessage error={close.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Volver', 'Back')}
          </button>
          <button type="button" disabled={close.isPending} onClick={() => close.mutate()}>
            {close.isPending ? <ButtonSpinner /> : <Flag />}
            {tr('Terminar ruta', 'Finish route')}
          </button>
        </div>
      </div>
    </Modal>
  )
}

/**
 * Records how a stop went when the driver cannot: delivered in full, or not delivered and why. There is no photo or
 * signature; the stop keeps a note that the office recorded it.
 */
export function OutcomeDialog({ stop, onClose }: { stop: StopView; onClose: () => void }) {
  const toast = useToast()
  const refresh = useDispatchRefresh()
  const [delivered, setDelivered] = useState(true)
  const [reason, setReason] = useState('CUSTOMER_CLOSED')
  const [notes, setNotes] = useState('')
  const record = useMutation({
    mutationFn: () => dispatch.recordOutcome(stop.id, delivered, delivered ? null : reason, notes.trim() || null),
    onSuccess: () => {
      toast.success(
        delivered
          ? tr(`${stop.customerName}: entregada`, `${stop.customerName}: delivered`)
          : tr(`${stop.customerName}: no entregada`, `${stop.customerName}: not delivered`),
      )
      refresh()
      onClose()
    },
  })
  return (
    <Modal
      title={tr(`Registrar ${stop.customerName}`, `Record ${stop.customerName}`)}
      description={tr(
        'Para cuando el chofer no puede hacerlo desde su app; queda sin foto ni firma.',
        'For when the driver cannot do it from their app; it stays without photo or signature.',
      )}
      icon={ClipboardCheck}
      onClose={onClose}
    >
      <div className="stack">
        <div className="segmented" role="group" aria-label={tr('Resultado', 'Outcome')}>
          <button type="button" aria-pressed={delivered} onClick={() => setDelivered(true)}>
            <PackageCheck />
            {tr('Se entregó completa', 'Delivered in full')}
          </button>
          <button type="button" aria-pressed={!delivered} onClick={() => setDelivered(false)}>
            <PackageX />
            {tr('No se entregó', 'Not delivered')}
          </button>
        </div>
        {!delivered && (
          <Field label={tr('Motivo', 'Reason')}>
            <ReasonSelect value={reason} onChange={setReason} />
          </Field>
        )}
        <Field
          label={tr('Nota (opcional)', 'Note (optional)')}
          hint={tr('Por ejemplo: «Confirmó por teléfono el chofer».', 'For example: “The driver confirmed by phone”.')}
        >
          <input maxLength={300} value={notes} onChange={(event) => setNotes(event.target.value)} />
        </Field>
        <ErrorMessage error={record.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Volver', 'Back')}
          </button>
          <button type="button" disabled={record.isPending} onClick={() => record.mutate()}>
            {record.isPending ? <ButtonSpinner /> : <ClipboardCheck />}
            {tr('Registrar', 'Record')}
          </button>
        </div>
      </div>
    </Modal>
  )
}

/**
 * For who plans, on a route not yet finished: ends it from the office.
 */
export function CloseRouteButton({ route, small = false }: { route: RouteSummary; small?: boolean }) {
  const session = useSession()
  const [open, setOpen] = useState(false)
  if (!canPlan(session.role) || route.status === 'COMPLETED') {
    return null
  }
  return (
    <>
      <button type="button" className={small ? 'secondary sm' : 'secondary'} onClick={() => setOpen(true)}>
        <Flag />
        {tr('Terminar ruta', 'Finish route')}
      </button>
      {open && <CloseRouteDialog route={route} onClose={() => setOpen(false)} />}
    </>
  )
}

/**
 * Routes of earlier days nobody finished: the office closes them here instead of waiting on the driver.
 */
export function UnfinishedRoutes() {
  const session = useSession()
  const day = today()
  const unfinished = useQuery({
    queryKey: ['unfinished-routes', day],
    queryFn: () => dispatch.unfinished(day),
    refetchInterval: 5 * 60_000,
  })
  const [closing, setClosing] = useState<RouteSummary | null>(null)
  const list = unfinished.data ?? []
  if (list.length === 0) {
    return null
  }
  const editable = canPlan(session.role)
  return (
    <div className="alert alert-warning unfinished-routes">
      <strong>
        {list.length === 1
          ? tr('Una ruta de un día anterior sigue abierta', 'A route from an earlier day is still open')
          : tr(`${list.length} rutas de días anteriores siguen abiertas`, `${list.length} routes from earlier days are still open`)}
      </strong>
      <small>
        {editable
          ? tr(
              'Termínalas para que sus paradas pendientes queden como no entregadas y puedas reprogramar sus pedidos.',
              'Finish them so their pending stops are marked as not delivered and you can reschedule their orders.',
            )
          : tr('Quien planifica puede terminarlas para reprogramar sus pedidos.', 'A planner can finish them to reschedule their orders.')}
      </small>
      <ul>
        {list.map((route) => (
          <li key={route.id}>
            <Link to={`/monitoreo/rutas/${route.id}`}>
              <span className="capitalize">{longDate(route.serviceDate)}</span> · {route.vehicleName} ·{' '}
              {route.driverName ?? tr('Sin chofer', 'No driver')} · {tr(`${route.stopsOpen} sin cerrar`, `${route.stopsOpen} open`)}
            </Link>
            {editable && (
              <button type="button" className="secondary sm" onClick={() => setClosing(route)}>
                <Flag />
                {tr('Terminar', 'Finish')}
              </button>
            )}
          </li>
        ))}
      </ul>
      {closing && <CloseRouteDialog route={closing} onClose={() => setClosing(null)} />}
    </div>
  )
}
