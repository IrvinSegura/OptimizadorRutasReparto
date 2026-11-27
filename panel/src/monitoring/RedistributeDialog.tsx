import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRightLeft, CircleAlert, PackageOpen, Truck } from 'lucide-react'
import { useState } from 'react'
import { dispatch } from '../api/endpoints'
import { useSession } from '../api/session'
import type { RedistributionBlocker, RedistributionProposal, RouteSummary } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, EmptyState, ErrorMessage, Modal, Skeleton } from '../components/ui'
import { distance, timeOfDay } from '../lib/format'
import { canPlan } from '../lib/labels'
import './reoptimize.css'
import { language, tr } from '../lib/i18n'

export const BLOCKERS: Record<RedistributionBlocker, string> = {
  NO_ROUTES: tr('No hay otras rutas sin terminar ese día', 'No other unfinished routes that day'),
  SKILLS: tr('Ningún otro vehículo tiene lo que pide el cliente', 'No other vehicle has what the customer requires'),
  LATE: tr('Llegaría tarde en cualquier ruta', 'It would be late on any route'),
  MAKES_OTHERS_LATE: tr('Haría llegar tarde a otras paradas', 'It would make other stops late'),
  CAPACITY: tr('No cabe en ningún otro camión', 'It does not fit in any other truck'),
  SHIFT: tr('El camión regresaría después de su turno', 'The truck would return after its shift'),
  WORKDAY: tr('Se pasaría la jornada del chofer', 'The driver’s workday would run over'),
}

/** "3 de 5 paradas tienen lugar en 2 rutas" */
export function headline(proposal: Pick<RedistributionProposal, 'pending' | 'receivers'>): string {
  const moving = proposal.receivers.reduce((sum, receiver) => sum + receiver.received.length, 0)
  if (proposal.pending === 0) {
    return tr('No le quedan paradas pendientes por repartir.', 'It has no pending stops left to hand out.')
  }
  if (moving === 0) {
    return tr(
      `Ninguna de sus ${proposal.pending} paradas pendientes cabe en otra ruta sin romper una regla.`,
      `None of its ${proposal.pending} pending stops fits in another route without breaking a rule.`,
    )
  }
  const routes = proposal.receivers.length
  if (language === 'en') {
    const stops = moving === proposal.pending ? (moving === 1 ? 'Its pending stop has' : `All ${moving} pending stops have`) : `${moving} of ${proposal.pending} stops ${moving === 1 ? 'has' : 'have'}`
    return `${stops} room in ${routes === 1 ? 'another route' : `${routes} routes`}.`
  }
  const all = moving === 1 ? 'Su parada pendiente tiene' : `Las ${moving} paradas pendientes tienen`
  const of = moving === proposal.pending ? all : `${moving} de ${proposal.pending} paradas ${moving === 1 ? 'tiene' : 'tienen'}`
  return `${of} lugar en ${routes === 1 ? 'otra ruta' : `${routes} rutas`}.`
}

/** For a vehicle that cannot go on: hands its pending stops to the day's other routes. */
export function RedistributeButton({ route }: { route: RouteSummary }) {
  const session = useSession()
  const [open, setOpen] = useState(false)
  if (!canPlan(session.role) || route.status === 'COMPLETED' || route.stopsOpen < 1) {
    return null
  }
  return (
    <>
      <button type="button" className="secondary" onClick={() => setOpen(true)}>
        <ArrowRightLeft />
        {tr('Repartir sus paradas', 'Hand out its stops')}
      </button>
      {open && (
        <Modal
          title={tr(`Repartir las paradas de ${route.vehicleName}`, `Hand out ${route.vehicleName}’s stops`)}
          description={tr(
            'Para un camión que no puede seguir (falla, accidente). Cada parada pendiente va a la ruta donde cabe sin llegar tarde ni pasarse de capacidad o turno; lo ya visitado y la parada que está atendiendo se quedan.',
            'For a truck that cannot go on (breakdown, accident). Each pending stop goes to the route where it fits without being late or going over capacity or shift; what was already visited and the stop being served stay.',
          )}
          icon={ArrowRightLeft}
          onClose={() => setOpen(false)}
          wide
        >
          <Redistribution routeId={route.id} onDone={() => setOpen(false)} />
        </Modal>
      )}
    </>
  )
}

function Redistribution({ routeId, onDone }: { routeId: string; onDone: () => void }) {
  const proposal = useQuery({
    queryKey: ['redistribution', routeId],
    queryFn: () => dispatch.redistribution(routeId),
    staleTime: 0,
    gcTime: 0,
  })
  if (proposal.isPending) {
    return (
      <div className="reopt-loading" aria-busy>
        <Skeleton height={48} />
        <Skeleton height={160} />
      </div>
    )
  }
  if (proposal.error) {
    return <ErrorMessage error={proposal.error} />
  }
  return <ProposalView proposal={proposal.data} onApplied={onDone} onRefresh={() => void proposal.refetch()} />
}

function ProposalView({
  proposal,
  onApplied,
  onRefresh,
}: {
  proposal: RedistributionProposal
  onApplied: () => void
  onRefresh: () => void
}) {
  const toast = useToast()
  const queryClient = useQueryClient()
  const moving = proposal.receivers.reduce((sum, receiver) => sum + receiver.received.length, 0)
  const apply = useMutation({
    mutationFn: () =>
      dispatch.applyRedistribution(
        proposal.routeId,
        proposal.receivers.map((receiver) => ({ routeId: receiver.routeId, order: receiver.order })),
      ),
    onSuccess: (after) => {
      for (const id of [proposal.routeId, ...proposal.receivers.map((receiver) => receiver.routeId)]) {
        void queryClient.invalidateQueries({ queryKey: ['route', id] })
        void queryClient.invalidateQueries({ queryKey: ['tracking-route', id] })
      }
      void queryClient.invalidateQueries({ queryKey: ['routes'] })
      void queryClient.invalidateQueries({ queryKey: ['reoptimization'] })
      toast.success(
        moving === 1 ? tr('1 parada movida', '1 stop moved') : tr(`${moving} paradas movidas`, `${moving} stops moved`),
        after.pending > 0
          ? tr(
              `Los choferes ya recibieron el aviso. ${after.pending} ${after.pending === 1 ? 'parada sigue' : 'paradas siguen'} en ${proposal.vehicleName}.`,
              `The drivers have been notified. ${after.pending} ${after.pending === 1 ? 'stop stays' : 'stops stay'} on ${proposal.vehicleName}.`,
            )
          : tr('Los choferes ya recibieron el aviso.', 'The drivers have been notified.'),
      )
      onApplied()
    },
  })
  const stale = (apply.error as { code?: string } | null)?.code === 'ROUTE_CHANGED'

  if (proposal.pending === 0) {
    return (
      <EmptyState icon={PackageOpen} title={tr('Nada que repartir', 'Nothing to hand out')} compact>
        {tr(
          'No le quedan paradas pendientes; la que está atendiendo se queda con ella.',
          'It has no pending stops left; the one being served stays with it.',
        )}
      </EmptyState>
    )
  }

  return (
    <div className="reopt">
      <p className={moving > 0 ? 'redist-headline' : 'redist-headline none'}>{headline(proposal)}</p>

      {proposal.receivers.map((receiver) => {
        const later = (new Date(receiver.returnsAfter).getTime() - new Date(receiver.returnsBefore).getTime()) / 60_000
        return (
          <section key={receiver.routeId} className="redist-receiver">
            <header>
              <div>
                <strong>
                  <Truck /> {receiver.vehicleName}
                </strong>
                <span className="muted">{receiver.driverName ?? tr('Sin chofer', 'No driver')}</span>
              </div>
              <span className="muted redist-cost">
                +{receiver.received.length}{' '}
                {receiver.received.length === 1 ? tr('parada', 'stop') : tr('paradas', 'stops')} · {tr('regresa', 'returns')}{' '}
                {timeOfDay(receiver.returnsAfter)}
                {later >= 1 && tr(` (${Math.round(later)} min después)`, ` (${Math.round(later)} min later)`)}
                {receiver.addedMeters >= 100 && ` · +${distance(receiver.addedMeters)}`}
              </span>
            </header>
            <table className="reopt-table">
              <thead>
                <tr>
                  <th scope="col">{tr('Lugar', 'Place')}</th>
                  <th scope="col">{tr('Parada', 'Stop')}</th>
                  <th scope="col" className="end">
                    {tr('Llegaría', 'Would arrive')}
                  </th>
                </tr>
              </thead>
              <tbody>
                {receiver.received.map((stop) => (
                  <tr key={stop.stopId}>
                    <td>
                      <span className="reopt-position">{stop.position}</span>
                    </td>
                    <td className="reopt-customer">{stop.customerName}</td>
                    <td className="end">{timeOfDay(stop.arrival)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        )
      })}

      {proposal.left.length > 0 && (
        <section className="redist-left">
          <h3>
            <CircleAlert /> {tr(`Se quedan en ${proposal.vehicleName}`, `Staying on ${proposal.vehicleName}`)} ({proposal.left.length})
          </h3>
          <p className="muted">{tr('Muévelas a mano, cancélalas o reprograma sus pedidos.', 'Move them by hand, cancel them or reschedule their orders.')}</p>
          <ul>
            {proposal.left.map((stop) => (
              <li key={stop.stopId}>
                <strong>{stop.customerName}</strong>
                <span className="muted">{BLOCKERS[stop.reason] ?? stop.reason}</span>
              </li>
            ))}
          </ul>
        </section>
      )}

      {stale ? (
        <div className="reopt-stale">
          <span>
            {tr(
              'Las rutas cambiaron mientras revisabas. Pide una propuesta nueva.',
              'The routes changed while you were reviewing. Ask for a new proposal.',
            )}
          </span>
          <button type="button" className="secondary sm" onClick={onRefresh}>
            {tr('Actualizar propuesta', 'Refresh proposal')}
          </button>
        </div>
      ) : (
        <ErrorMessage error={apply.error} />
      )}
      {moving > 0 && (
        <div className="actions reopt-actions">
          <span className="muted reopt-note">
            <PackageOpen />
            {proposal.routeStatus === 'STARTED'
              ? tr(
                  `La mercancía va en ${proposal.vehicleName}: coordina el trasbordo.`,
                  `The goods are on ${proposal.vehicleName}: arrange the transfer.`,
                )
              : tr('Carga esos pedidos en los camiones que los reciben.', 'Load those orders onto the trucks that receive them.')}
          </span>
          <button type="button" disabled={apply.isPending || stale} onClick={() => apply.mutate()}>
            {apply.isPending ? <ButtonSpinner /> : <ArrowRightLeft />}
            {tr('Mover', 'Move')} {moving} {moving === 1 ? tr('parada', 'stop') : tr('paradas', 'stops')}
          </button>
        </div>
      )}
    </div>
  )
}
