import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Route as RouteIcon } from 'lucide-react'
import { useState } from 'react'
import { sales } from '../api/endpoints'
import { useSession } from '../api/session'
import type { SalesRouteView, SalesVisitStatus } from '../api/types'
import { Badge, ButtonSpinner, DateNav, ErrorMessage, type Tone } from '../components/ui'
import { addDays, distance, integer, shortDate, shortTime, today } from '../lib/format'
import { canPlan } from '../lib/labels'
import { tr } from '../lib/i18n'

const VISIT_STATUS: Record<SalesVisitStatus, { label: string; tone: Tone }> = {
  PENDING: { label: tr('Pendiente', 'Pending'), tone: 'neutral' },
  ORDERED: { label: tr('Pidió', 'Ordered'), tone: 'success' },
  NO_ORDER: { label: tr('Sin pedido', 'No order'), tone: 'warning' },
}

export function DayRoutes() {
  const session = useSession()
  const planner = canPlan(session.role)
  const queryClient = useQueryClient()
  const [date, setDate] = useState(() => addDays(today(), 1))
  const day = useQuery({ queryKey: ['sales', 'routes', date], queryFn: () => sales.routes(date) })
  const build = useMutation({
    mutationFn: () => sales.buildRoutes(date),
    onSuccess: (built) => queryClient.setQueryData(['sales', 'routes', date], built),
  })
  const started = (day.data?.ordered ?? 0) + (day.data?.noOrder ?? 0) > 0
  return (
    <>
      <div className="toolbar sales-day-toolbar">
        <DateNav value={date} onChange={setDate} />
        {planner && date >= today() && !started && (
          <button type="button" onClick={() => build.mutate()} disabled={build.isPending}>
            {build.isPending ? <ButtonSpinner /> : <RouteIcon />}
            {day.data?.routes.length ? tr('Volver a armar rutas', 'Rebuild routes') : tr('Armar rutas', 'Build routes')}
          </button>
        )}
      </div>
      <ErrorMessage error={day.error ?? build.error} />
      {day.data && day.data.routes.length > 0 && (
        <p className="sales-summary">
          <span>{tr(`${integer(day.data.visits)} visitas`, `${integer(day.data.visits)} visits`)}</span>
          <span>{tr(`${integer(day.data.ordered)} con pedido`, `${integer(day.data.ordered)} with an order`)}</span>
          <span>{tr(`${integer(day.data.noOrder)} sin pedido`, `${integer(day.data.noOrder)} without an order`)}</span>
          {day.data.unscheduled > 0 && (
            <Badge tone="warning">
              {tr(`${integer(day.data.unscheduled)} no caben en la jornada`, `${integer(day.data.unscheduled)} do not fit in the workday`)}
            </Badge>
          )}
          <span className="muted">
            {tr('Los pedidos se entregan el', 'Orders are delivered on')} {shortDate(day.data.deliveryDate).toLowerCase()}
          </span>
        </p>
      )}
      {day.data && day.data.routes.length === 0 && (
        <p className="muted sales-empty">
          {tr(
            'Sin rutas este día. Ármalas cuando las tiendas tengan vendedor y días (pestaña Territorio).',
            'No routes this day. Build them once the stores have a rep and days (Territory tab).',
          )}
        </p>
      )}
      <div className="sales-routes">
        {day.data?.routes.map((route) => <RouteCard key={route.id} route={route} />)}
      </div>
    </>
  )
}

function RouteCard({ route }: { route: SalesRouteView }) {
  return (
    <article className="card sales-route">
      <header>
        <strong>{route.repName ?? tr('Vendedor', 'Sales rep')}</strong>
        <span className="muted">
          {route.leavesAt ? `${shortTime(route.leavesAt)}–${shortTime(route.returnsAt)} · ` : ''}
          {distance(route.distanceMeters)} · {tr(`${route.visits.length} tiendas`, `${route.visits.length} stores`)}
        </span>
      </header>
      <ol>
        {route.visits.map((visit) => (
          <li key={visit.id}>
            <span className="sales-seq">{visit.sequence ?? '—'}</span>
            <span className="sales-time mono">{visit.arrivesAt ? shortTime(visit.arrivesAt) : tr('Sin hora', 'No time')}</span>
            <span className="sales-store">
              {visit.customerName ?? '—'}
              {visit.label && <span className="muted"> · {visit.label}</span>}
            </span>
            <Badge tone={VISIT_STATUS[visit.status].tone} title={visit.noOrderReason ?? undefined}>
              {VISIT_STATUS[visit.status].label}
            </Badge>
          </li>
        ))}
      </ol>
    </article>
  )
}
