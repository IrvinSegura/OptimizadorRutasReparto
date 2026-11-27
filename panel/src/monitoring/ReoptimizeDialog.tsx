import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRight, CheckCircle2, Clock, MapPinOff, Route as RouteIcon, Shuffle, Sparkles, TriangleAlert } from 'lucide-react'
import { useState } from 'react'
import { dispatch } from '../api/endpoints'
import { useSession } from '../api/session'
import type { OrderSummary, RouteProposal, RouteSummary } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, EmptyState, ErrorMessage, Modal, Skeleton } from '../components/ui'
import { distance, duration, timeOfDay } from '../lib/format'
import { canPlan } from '../lib/labels'
import './reoptimize.css'
import { tr } from '../lib/i18n'

/** What the new order gains, in a few words, or null when it gains nothing. */
export function gains(proposal: Pick<RouteProposal, 'current' | 'proposed'>): string[] {
  const { current, proposed } = proposal
  const lines: string[] = []
  const fixedLate = current.lateStops - proposed.lateStops
  if (fixedLate > 0) {
    lines.push(
      fixedLate === 1
        ? tr('1 parada deja de llegar tarde', '1 stop is no longer late')
        : tr(`${fixedLate} paradas dejan de llegar tarde`, `${fixedLate} stops are no longer late`),
    )
  } else if (fixedLate === 0 && current.lateMinutes - proposed.lateMinutes >= 1) {
    lines.push(
      tr(
        `${current.lateMinutes - proposed.lateMinutes} min menos de retraso`,
        `${current.lateMinutes - proposed.lateMinutes} min less delay`,
      ),
    )
  }
  if (current.overShift && !proposed.overShift) {
    lines.push(tr('regresa dentro del turno', 'returns within the shift'))
  } else if (current.overWorkday && !proposed.overWorkday) {
    lines.push(tr('la jornada ya no se pasa', 'the workday no longer runs over'))
  }
  const fixedZones = current.zoneStops - proposed.zoneStops
  if (fixedZones > 0) {
    lines.push(
      fixedZones === 1
        ? tr('1 parada sale del horario restringido', '1 stop leaves the restricted hours')
        : tr(`${fixedZones} paradas salen del horario restringido`, `${fixedZones} stops leave the restricted hours`),
    )
  }
  const sooner = (new Date(current.returnsAt).getTime() - new Date(proposed.returnsAt).getTime()) / 1000
  if (sooner >= 60) {
    lines.push(tr(`regresa ${duration(sooner)} antes`, `returns ${duration(sooner)} sooner`))
  }
  const shorter = current.meters - proposed.meters
  if (shorter >= 100) {
    lines.push(tr(`${distance(shorter)} menos`, `${distance(shorter)} shorter`))
  }
  return lines
}

function useInvalidateRoutes() {
  const queryClient = useQueryClient()
  return (routeId: string) => {
    void queryClient.invalidateQueries({ queryKey: ['routes'] })
    void queryClient.invalidateQueries({ queryKey: ['route', routeId] })
    void queryClient.invalidateQueries({ queryKey: ['tracking-route', routeId] })
    void queryClient.invalidateQueries({ queryKey: ['reoptimization'] })
  }
}

/** Opens the proposal for one route; only while it still has stops ahead and the person can plan. */
export function ReoptimizeRouteButton({ route }: { route: RouteSummary }) {
  const session = useSession()
  const [open, setOpen] = useState(false)
  if (!canPlan(session.role) || route.status === 'COMPLETED' || route.stopsOpen < 2) {
    return null
  }
  return (
    <>
      <button type="button" className="secondary" onClick={() => setOpen(true)}>
        <Shuffle />
        {tr('Reordenar lo que falta', 'Reorder what is left')}
      </button>
      {open && (
        <Modal
          title={tr(`Reordenar ${route.vehicleName}`, `Reorder ${route.vehicleName}`)}
          description={tr(
            'Desde donde va el camión y a la hora de ahora. Las paradas ya visitadas y la que está atendiendo no se mueven.',
            'From where the truck is and as of now. Stops already visited and the one being served stay put.',
          )}
          icon={Shuffle}
          onClose={() => setOpen(false)}
          wide
        >
          <SingleRoute routeId={route.id} onDone={() => setOpen(false)} />
        </Modal>
      )}
    </>
  )
}

function SingleRoute({ routeId, onDone }: { routeId: string; onDone: () => void }) {
  const proposal = useQuery({
    queryKey: ['reoptimization', routeId],
    queryFn: () => dispatch.reoptimization(routeId),
    staleTime: 0,
    gcTime: 0,
  })
  if (proposal.isPending) {
    return <ProposalLoading />
  }
  if (proposal.error) {
    return <ErrorMessage error={proposal.error} />
  }
  return <ProposalView proposal={proposal.data} onApplied={onDone} onRefresh={() => void proposal.refetch()} />
}

/** Every route of the day that can do better, each with its own proposal to apply. */
export function ReoptimizeDayButton({ date, routes }: { date: string; routes: RouteSummary[] }) {
  const session = useSession()
  const [open, setOpen] = useState(false)
  const unfinished = routes.filter((route) => route.status !== 'COMPLETED' && route.stopsOpen >= 2).length
  if (!canPlan(session.role) || unfinished === 0) {
    return null
  }
  return (
    <>
      <button type="button" className="secondary" onClick={() => setOpen(true)}>
        <Sparkles />
        {tr('Reoptimizar el día', 'Reoptimize the day')}
      </button>
      {open && (
        <Modal
          title={tr('Reoptimizar las rutas del día', 'Reoptimize the day’s routes')}
          description={tr(
            'Cada ruta sin terminar se reacomoda desde donde va ahora. Revisa cada propuesta y aplica las que te convengan.',
            'Each unfinished route is rearranged from where it is now. Review each proposal and apply the ones that suit you.',
          )}
          icon={Sparkles}
          onClose={() => setOpen(false)}
          wide
        >
          <WholeDay date={date} />
        </Modal>
      )}
    </>
  )
}

function WholeDay({ date }: { date: string }) {
  const proposals = useQuery({
    queryKey: ['reoptimization', 'day', date],
    queryFn: () => dispatch.reoptimizationOfDay(date),
    staleTime: 0,
    gcTime: 0,
  })
  const [openRoute, setOpenRoute] = useState<string | null>(null)
  const [applied, setApplied] = useState<string[]>([])
  if (proposals.isPending) {
    return <ProposalLoading />
  }
  if (proposals.error) {
    return <ErrorMessage error={proposals.error} />
  }
  const list = proposals.data.filter((proposal) => !applied.includes(proposal.routeId))
  if (list.length === 0) {
    return (
      <EmptyState
        icon={CheckCircle2}
        title={applied.length > 0 ? tr('Listo', 'Done') : tr('Todo va en su mejor orden', 'Everything is in its best order')}
        compact
      >
        {applied.length > 0
          ? tr(
              `Se aplicó el nuevo orden en ${applied.length} ${applied.length === 1 ? 'ruta' : 'rutas'}; los choferes ya recibieron el aviso.`,
              `The new order was applied to ${applied.length} ${applied.length === 1 ? 'route' : 'routes'}; the drivers have been notified.`,
            )
          : tr(
              'Ninguna ruta mejora cambiando el orden de lo que le falta.',
              'No route improves by changing the order of what it has left.',
            )}
      </EmptyState>
    )
  }
  return (
    <div className="reopt-day">
      <p className="muted reopt-day-lead">
        {list.length === 1
          ? tr('Una ruta puede mejorar.', 'One route can improve.')
          : tr(`${list.length} rutas pueden mejorar.`, `${list.length} routes can improve.`)}{' '}
        {tr('La de mayor ganancia va primero.', 'The one with the biggest gain comes first.')}
      </p>
      <ul className="reopt-route-list">
        {list.map((proposal) => {
          const isOpen = openRoute === proposal.routeId
          return (
            <li key={proposal.routeId} className={isOpen ? 'open' : undefined}>
              <button
                type="button"
                className="reopt-route-head"
                aria-expanded={isOpen}
                onClick={() => setOpenRoute(isOpen ? null : proposal.routeId)}
              >
                <span className="reopt-route-icon" aria-hidden>
                  <RouteIcon />
                </span>
                <span className="reopt-route-name">
                  <strong>{proposal.vehicleName}</strong>
                  <small className="muted">
                    {proposal.driverName ?? tr('Sin chofer', 'No driver')} ·{' '}
                    {tr(`${proposal.stops.length} paradas por hacer`, `${proposal.stops.length} stops to go`)}
                  </small>
                </span>
                <span className="reopt-gains">
                  {gains(proposal).map((line) => (
                    <span key={line} className="reopt-gain">
                      {line}
                    </span>
                  ))}
                </span>
              </button>
              {isOpen && (
                <div className="reopt-route-body">
                  <ProposalView
                    proposal={proposal}
                    onApplied={() => {
                      setApplied((current) => [...current, proposal.routeId])
                      setOpenRoute(null)
                    }}
                    onRefresh={() => void proposals.refetch()}
                  />
                </div>
              )}
            </li>
          )
        })}
      </ul>
    </div>
  )
}

function ProposalLoading() {
  return (
    <div className="reopt-loading" aria-busy>
      <Skeleton height={64} />
      <Skeleton height={180} />
    </div>
  )
}

function ProposalView({
  proposal,
  onApplied,
  onRefresh,
}: {
  proposal: RouteProposal
  onApplied: () => void
  onRefresh: () => void
}) {
  const toast = useToast()
  const invalidate = useInvalidateRoutes()
  const apply = useMutation({
    mutationFn: () => dispatch.applyReoptimization(proposal.routeId, proposal.stops.map((stop) => stop.stopId)),
    onSuccess: () => {
      invalidate(proposal.routeId)
      toast.success(
        tr(`Nuevo orden en ${proposal.vehicleName}`, `New order on ${proposal.vehicleName}`),
        tr('El chofer ya recibió el aviso.', 'The driver has been notified.'),
      )
      onApplied()
    },
  })
  const changed = proposal.stops.some((stop) => stop.currentPosition !== stop.proposedPosition)
  const stale = (apply.error as { code?: string } | null)?.code === 'ROUTE_CHANGED'
  return (
    <div className="reopt">
      <div className="reopt-compare">
        <Summary title={tr('Orden actual', 'Current order')} summary={proposal.current} />
        <ArrowRight className="reopt-arrow" aria-hidden />
        <Summary
          title={tr('Orden propuesto', 'Proposed order')}
          summary={proposal.proposed}
          against={proposal.current}
          highlight={proposal.improves}
        />
      </div>
      {!proposal.improves ? (
        <p className="reopt-best">
          <CheckCircle2 />
          {tr(
            `El orden actual ya es el mejor para lo que falta${proposal.visited > 0 ? ` (${proposal.visited} paradas ya cerradas)` : ''}.`,
            `The current order is already the best for what is left${proposal.visited > 0 ? ` (${proposal.visited} stops already closed)` : ''}.`,
          )}
        </p>
      ) : (
        <div className="reopt-table-wrap">
          <table className="reopt-table">
            <thead>
              <tr>
                <th scope="col">{tr('Nuevo', 'New')}</th>
                <th scope="col">{tr('Parada', 'Stop')}</th>
                <th scope="col" className="end">
                  {tr('Llega ahora', 'Arrives now')}
                </th>
                <th scope="col" className="end">
                  {tr('Llegaría', 'Would arrive')}
                </th>
              </tr>
            </thead>
            <tbody>
              {proposal.stops.map((stop) => {
                const moved = stop.proposedPosition - stop.currentPosition
                return (
                  <tr key={stop.stopId} className={moved !== 0 ? 'moved' : undefined}>
                    <td>
                      <span className="reopt-position">{stop.proposedPosition}</span>
                      {moved !== 0 && (
                        <span
                          className={`reopt-move ${moved < 0 ? 'up' : 'down'}`}
                          title={tr(`Antes era la ${stop.currentPosition}`, `It was number ${stop.currentPosition}`)}
                        >
                          {moved < 0 ? '↑' : '↓'}
                          {Math.abs(moved)}
                        </span>
                      )}
                    </td>
                    <td className="reopt-customer">{stop.customerName}</td>
                    <td className="end">
                      <span className={stop.lateNow ? 'reopt-late' : undefined}>
                        {timeOfDay(stop.currentArrival)}
                        {stop.lateNow && <TriangleAlert aria-label={tr('Tarde', 'Late')} />}
                      </span>
                    </td>
                    <td className="end">
                      <span className={stop.lateProposed ? 'reopt-late' : stop.lateNow ? 'reopt-fixed' : undefined}>
                        {timeOfDay(stop.proposedArrival)}
                        {stop.lateProposed && <TriangleAlert aria-label={tr('Tarde', 'Late')} />}
                        {stop.zoneClosedProposed && <MapPinOff aria-label={tr('Zona restringida a esa hora', 'Zone restricted at that time')} />}
                      </span>
                    </td>
                  </tr>
                )
              })}
            </tbody>
          </table>
        </div>
      )}
      {stale ? (
        <div className="reopt-stale">
          <span>
            {tr(
              'Las paradas cambiaron mientras revisabas. Pide una propuesta nueva.',
              'The stops changed while you were reviewing. Ask for a new proposal.',
            )}
          </span>
          <button type="button" className="secondary sm" onClick={onRefresh}>
            {tr('Actualizar propuesta', 'Refresh proposal')}
          </button>
        </div>
      ) : (
        <ErrorMessage error={apply.error} />
      )}
      {proposal.improves && changed && (
        <div className="actions reopt-actions">
          <span className="muted reopt-note">
            <Clock /> {tr('El chofer recibe un aviso con el nuevo orden.', 'The driver gets a notification with the new order.')}
          </span>
          <button type="button" disabled={apply.isPending || stale} onClick={() => apply.mutate()}>
            {apply.isPending ? <ButtonSpinner /> : <Shuffle />}
            {tr('Aplicar nuevo orden', 'Apply new order')}
          </button>
        </div>
      )}
    </div>
  )
}

function Summary({
  title,
  summary,
  against,
  highlight = false,
}: {
  title: string
  summary: OrderSummary
  against?: OrderSummary
  highlight?: boolean
}) {
  const better = (now: number, before: number | undefined) =>
    before === undefined ? undefined : now < before ? 'better' : now > before ? 'worse' : undefined
  return (
    <section className={`reopt-summary${highlight ? ' highlight' : ''}`}>
      <h3>{title}</h3>
      <dl>
        <div>
          <dt>{tr('Regresa', 'Returns')}</dt>
          <dd className={better(new Date(summary.returnsAt).getTime(), against && new Date(against.returnsAt).getTime())}>
            {timeOfDay(summary.returnsAt)}
          </dd>
        </div>
        <div>
          <dt>{tr('Recorrido', 'Distance')}</dt>
          <dd className={better(summary.meters, against?.meters)}>{distance(summary.meters)}</dd>
        </div>
        <div>
          <dt>{tr('Tarde', 'Late')}</dt>
          <dd
            className={
              against && summary.lateStops === against.lateStops
                ? better(summary.lateMinutes, against.lateMinutes)
                : better(summary.lateStops, against?.lateStops)
            }
          >
            {summary.lateStops === 0 ? tr('Ninguna', 'None') : `${summary.lateStops} (${summary.lateMinutes} min)`}
          </dd>
        </div>
        {(summary.zoneStops > 0 || (against && against.zoneStops > 0)) && (
          <div>
            <dt>{tr('En zona cerrada', 'In a closed zone')}</dt>
            <dd className={better(summary.zoneStops, against?.zoneStops)}>{summary.zoneStops}</dd>
          </div>
        )}
      </dl>
      {(summary.overShift || summary.overWorkday) && (
        <p className="reopt-warning">
          <TriangleAlert />
          {summary.overShift
            ? tr('Regresa después del turno', 'Returns after the shift')
            : tr('Jornada demasiado larga', 'Workday too long')}
        </p>
      )}
    </section>
  )
}
