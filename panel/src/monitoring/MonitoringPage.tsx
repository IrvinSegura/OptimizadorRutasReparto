import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Activity,
  BatteryMedium,
  Bell,
  CalendarClock,
  Check,
  CircleCheck,
  Clock,
  MapPinOff,
  MessageSquareText,
  MessagesSquare,
  PackageX,
  Wrench,
  Route as RouteIcon,
  TriangleAlert,
  Truck,
  Wallet,
  WifiOff,
  type LucideIcon,
} from 'lucide-react'
import { useEffect, useMemo, useState } from 'react'
import { useLocation, useSearchParams } from 'react-router'
import { alerts as alertsApi, dispatch, tracking } from '../api/endpoints'
import { useSession } from '../api/session'
import { followEvents } from '../api/sse'
import type { AlertKind, AlertView, CustomerRequestKind, IncidentView, RouteSummary, VehiclePosition } from '../api/types'
import { CustomerReply } from '../components/CustomerReply'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, DateNav, Empty, ErrorMessage, Field, KpiTile, Meter, PageHeader, Spinner } from '../components/ui'
import { breakLabel, dateTime, longDate, money, today } from '../lib/format'
import { ChangesBadge } from './ChangesBadge'
import { ALERT_KIND, CHECK_ITEMS, CUSTOMER_REQUEST, FAILURE_REASONS, INCIDENT_KINDS, ROUTE_STATUS, ROUTE_TONE, canPlan } from '../lib/labels'
import { groupAlerts } from './alert-groups'
import { IncidentThread } from './IncidentThread'
import { LiveMap, isStale } from './LiveMap'
import { RoutePanel } from './RoutePanel'
import { ReoptimizeDayButton } from './ReoptimizeDialog'
import { UnfinishedRoutes } from './OfficeClose'
import { locale, tr } from '../lib/i18n'

function timeOf(iso: string | null | undefined): string {
  return iso ? new Date(iso).toLocaleTimeString(locale, { hour: '2-digit', minute: '2-digit' }) : '—'
}

function ago(iso: string | null): string {
  if (!iso) {
    return tr('sin señal aún', 'no signal yet')
  }
  const minutes = Math.round((Date.now() - new Date(iso).getTime()) / 60_000)
  return minutes < 1
    ? tr('hace un momento', 'a moment ago')
    : minutes < 60
      ? tr(`hace ${minutes} min`, `${minutes} min ago`)
      : tr(`a las ${timeOf(iso)}`, `at ${timeOf(iso)}`)
}

/**
 * The day as it happens: where each truck is, how far along its route, and what needs the dispatcher now.
 */
const INCIDENTS_ID = 'incidentes'
const ALERTS_ID = 'alertas'

/** Scrolls the side list to a section and gives it a moment of highlight. */
function reveal(id: string) {
  const section = document.getElementById(id)
  if (!section) return
  section.scrollIntoView({ behavior: 'smooth', block: 'start' })
  section.classList.remove('flash')
  // Restart the animation when it is asked for twice in a row
  void section.offsetWidth
  section.classList.add('flash')
}

export function MonitoringPage() {
  const [params, setParams] = useSearchParams()
  const { hash } = useLocation()
  const date = params.get('fecha') ?? today()
  const selected = params.get('ruta')
  const queryClient = useQueryClient()
  const [live, setLive] = useState(false)
  // Re-render every half minute so "hace N min" and stale trucks stay true without new events
  const [, setTick] = useState(0)
  useEffect(() => {
    const timer = setInterval(() => setTick((tick) => tick + 1), 30_000)
    return () => clearInterval(timer)
  }, [])

  const routes = useQuery({ queryKey: ['routes', date], queryFn: () => dispatch.routes(date) })
  // A refetch that started before a live position arrived must not put the truck back where it was
  const positions = useQuery({
    queryKey: ['positions', date],
    queryFn: async () =>
      newestPositions(await tracking.positions(date), queryClient.getQueryData<VehiclePosition[]>(['positions', date])),
  })
  const incidents = useQuery({ queryKey: ['incidents', date], queryFn: () => dispatch.incidents(date, 'OPEN') })
  // Delays and detours are noticed by the server between events: a slow poll catches them
  const alerts = useQuery({ queryKey: ['alerts', date], queryFn: () => alertsApi.day(date), refetchInterval: 30_000 })
  const detail = useQuery({
    queryKey: ['route', selected],
    queryFn: () => dispatch.route(selected!),
    enabled: Boolean(selected),
  })
  const trace = useQuery({
    queryKey: ['tracking-route', selected],
    queryFn: () => tracking.route(selected!),
    enabled: Boolean(selected),
  })

  useEffect(() => {
    const controller = new AbortController()
    void followEvents(
      tracking.eventsPath(date),
      (event) => {
        setLive(true)
        if (event.event === 'ready') {
          // Connected again: whatever happened while the stream was down arrives only by reading the day again
          for (const key of ['routes', 'positions', 'incidents', 'alerts']) {
            void queryClient.invalidateQueries({ queryKey: [key, date] })
          }
          void queryClient.invalidateQueries({ queryKey: ['route'] })
          void queryClient.invalidateQueries({ queryKey: ['tracking-route'] })
        } else if (event.event === 'position') {
          const position = JSON.parse(event.data) as VehiclePosition
          queryClient.setQueryData<VehiclePosition[]>(['positions', date], (current) =>
            withPosition(position, current),
          )
          // The path grows as the truck moves
          void queryClient.invalidateQueries({ queryKey: ['tracking-route', position.routeId] })
        } else if (event.event === 'route') {
          const change = JSON.parse(event.data) as { routeId: string }
          void queryClient.invalidateQueries({ queryKey: ['routes', date] })
          void queryClient.invalidateQueries({ queryKey: ['positions', date] })
          void queryClient.invalidateQueries({ queryKey: ['incidents', date] })
          void queryClient.invalidateQueries({ queryKey: ['alerts', date] })
          void queryClient.invalidateQueries({ queryKey: ['route', change.routeId] })
          void queryClient.invalidateQueries({ queryKey: ['tracking-route', change.routeId] })
        } else if (event.event === 'eta') {
          const change = JSON.parse(event.data) as { routeId: string }
          void queryClient.invalidateQueries({ queryKey: ['tracking-route', change.routeId] })
        }
      },
      controller.signal,
      () => setLive(false),
    )
    return () => controller.abort()
  }, [date, queryClient])

  const positionOf = useMemo(
    () => new Map((positions.data ?? []).map((position) => [position.routeId, position])),
    [positions.data],
  )
  const select = (routeId: string | null) => {
    const next = new URLSearchParams(params)
    if (routeId) {
      next.set('ruta', routeId)
    } else {
      next.delete('ruta')
    }
    setParams(next, { replace: true })
  }
  const list = routes.data ?? []
  const totals = list.reduce(
    (sum, route) => ({
      stops: sum.stops + route.stopsTotal,
      closed: sum.closed + route.stopsTotal - route.stopsOpen,
      started: sum.started + (route.status !== 'ASSIGNED' ? 1 : 0),
    }),
    { stops: 0, closed: 0, started: 0 },
  )

  const openIncidents = incidents.data?.length ?? 0
  const unseenAlerts = groupAlerts(alerts.data ?? []).filter((group) => group.pending.length > 0).length
  // Arriving from a card that pointed at the incidents (/monitoreo#incidentes): go to them once they are listed
  const hasIncidents = openIncidents > 0
  useEffect(() => {
    if (hash === `#${INCIDENTS_ID}` && hasIncidents) {
      reveal(INCIDENTS_ID)
    }
  }, [hash, hasIncidents])
  return (
    <section className="page">
      <PageHeader
        eyebrow={
          <>
            <CalendarClock />
            <span className="capitalize">{longDate(date)}</span>
          </>
        }
        title={
          <>
            {tr('Monitoreo', 'Monitoring')}
            <Badge tone={live ? 'success' : 'neutral'} live={live}>
              {live ? tr('En vivo', 'Live') : tr('Conectando…', 'Connecting…')}
            </Badge>
          </>
        }
        description={tr(
          'Dónde está cada camión, cuánto lleva de su ruta y qué necesita tu atención ahora.',
          'Where each truck is, how far along its route it is and what needs your attention now.',
        )}
        actions={
          <>
            <ReoptimizeDayButton date={date} routes={list} />
            <DateNav
              value={date}
              onChange={(next) => setParams({ fecha: next }, { replace: true })}
              label={tr('Día', 'Day')}
            />
          </>
        }
      />

      <dl className="kpis">
        <div className="kpi">
          <dt>
            <Truck />
            {tr('Rutas en la calle', 'Routes on the street')}
          </dt>
          <dd>
            {totals.started}{' '}
            <span className="muted" style={{ fontSize: '0.9rem', fontWeight: 500 }}>
              {tr('de', 'of')} {list.length}
            </span>
          </dd>
        </div>
        <div className="kpi">
          <dt>
            <CircleCheck />
            {tr('Paradas cerradas', 'Stops closed')}
          </dt>
          <dd>
            {totals.closed}{' '}
            <span className="muted" style={{ fontSize: '0.9rem', fontWeight: 500 }}>
              {tr('de', 'of')} {totals.stops}
            </span>
          </dd>
        </div>
        <KpiTile
          label={tr('Incidentes abiertos', 'Open incidents')}
          icon={TriangleAlert}
          value={openIncidents}
          status={openIncidents > 0 ? 'bad' : 'ok'}
          onOpen={openIncidents > 0 ? () => reveal(INCIDENTS_ID) : undefined}
          openLabel={tr('ir a los incidentes', 'go to the incidents')}
        />
        <KpiTile
          label={tr('Alertas sin ver', 'Unseen alerts')}
          icon={Bell}
          value={unseenAlerts}
          status={unseenAlerts > 0 ? 'bad' : 'ok'}
          onOpen={unseenAlerts > 0 ? () => reveal(ALERTS_ID) : undefined}
          openLabel={tr('ir a las alertas', 'go to the alerts')}
        />
      </dl>

      <UnfinishedRoutes />
      <ErrorMessage error={routes.error ?? positions.error} />

      <div className="monitor-body">
        <aside className="planner-side">
          <header className="side-header">
            <h2>{tr('Rutas del día', 'Routes of the day')}</h2>
            <Badge plain>{list.length}</Badge>
          </header>
          <div className="side-scroll">
            {routes.isPending ? (
              <Spinner />
            ) : list.length === 0 ? (
              <Empty icon={Activity}>{tr('No hay rutas publicadas para este día.', 'No routes published for this day.')}</Empty>
            ) : (
              <ul className="route-list">
                {list.map((route) => (
                  <RouteCard
                    key={route.id}
                    route={route}
                    position={positionOf.get(route.id)}
                    selected={route.id === selected}
                    onSelect={() => select(route.id === selected ? null : route.id)}
                  />
                ))}
              </ul>
            )}
            <Alerts alerts={alerts.data ?? []} onSelect={select} />
            <Incidents incidents={incidents.data ?? []} routes={list} />
          </div>
        </aside>
        <div className="planner-map">
          <LiveMap
            positions={positions.data ?? []}
            selected={selected}
            detail={selected ? detail.data : undefined}
            trace={selected ? trace.data : undefined}
            onSelect={(routeId) => select(routeId)}
          />
        </div>
      </div>

      {selected && detail.data && (
        <RoutePanel detail={detail.data} trace={trace.data} routes={list} onClose={() => select(null)} />
      )}
      {selected && detail.error && <ErrorMessage error={detail.error} />}
    </section>
  )
}

function RouteCard({
  route,
  position,
  selected,
  onSelect,
}: {
  route: RouteSummary
  position: VehiclePosition | undefined
  selected: boolean
  onSelect: () => void
}) {
  const closed = route.stopsTotal - route.stopsOpen
  return (
    <li className={selected ? 'selected' : ''}>
      <button type="button" className="route-head" onClick={onSelect}>
        <span className="grow stack-tight">
          <strong>
            {route.vehicleName}
            {route.plate ? ` · ${route.plate}` : ''}
          </strong>
          <small className="muted">{route.driverName ?? tr('Sin chofer', 'No driver')}</small>
          <span style={{ margin: '0.35rem 0 0.15rem' }}>
            <Meter
              value={closed}
              max={route.stopsTotal || 1}
              tone={route.stopsFailed > 0 ? 'warning' : 'success'}
              label={tr('Paradas cerradas', 'Stops closed')}
            />
          </span>
          <small className="num">
            {tr(`${closed} de ${route.stopsTotal} paradas`, `${closed} of ${route.stopsTotal} stops`)}
            {route.stopsFailed > 0 && tr(` · ${route.stopsFailed} sin entregar`, ` · ${route.stopsFailed} not delivered`)}
            {route.nextStopName && route.status === 'STARTED' && tr(` · sigue ${route.nextStopName}`, ` · next ${route.nextStopName}`)}
          </small>
          {route.status === 'STARTED' && position && (
            <small className={isStale(position) ? 'text-danger row' : 'muted row'} style={{ gap: 4 }}>
              {isStale(position) && <WifiOff size={12} />}
              {tr('Visto', 'Seen')} {ago(position.recordedAt)}
              {position.batteryPercent !== null && (
                <>
                  {' · '}
                  <BatteryMedium size={12} /> {position.batteryPercent}%
                </>
              )}
            </small>
          )}
          {route.cashCollectedCents > 0 && (
            <small className="muted row" style={{ gap: 4 }}>
              <Wallet size={12} />
              {tr('Cobrado', 'Collected')} {money(route.cashCollectedCents, route.currency)}
              {route.cashCountedCents !== null &&
                ` · ${tr('contado', 'counted')} ${money(route.cashCountedCents, route.currency)}`}
            </small>
          )}
        </span>
        <span className="stack-tight end">
          <Badge tone={ROUTE_TONE[route.status]}>{ROUTE_STATUS[route.status]}</Badge>
          {route.onBreakSince && <Badge tone="info">{breakLabel(route)}</Badge>}
          <ChangesBadge route={route} onlyUnseen />
          {route.openIncidents > 0 && (
            <Badge tone="danger">{tr(`${route.openIncidents} incidente(s)`, `${route.openIncidents} incident(s)`)}</Badge>
          )}
          {route.outsideGeofence > 0 && (
            <Badge tone="warning">{tr(`${route.outsideGeofence} fuera de zona`, `${route.outsideGeofence} outside the zone`)}</Badge>
          )}
        </span>
      </button>
    </li>
  )
}

function Incidents({ incidents, routes }: { incidents: IncidentView[]; routes: RouteSummary[] }) {
  const session = useSession()
  const queryClient = useQueryClient()
  const toast = useToast()
  const [resolving, setResolving] = useState<string | null>(null)
  const [talking, setTalking] = useState<string | null>(null)
  const [notes, setNotes] = useState('')
  const resolve = useMutation({
    mutationFn: (id: string) => dispatch.resolveIncident(id, notes.trim() || null),
    onSuccess: () => {
      toast.success(tr('Incidente atendido', 'Incident handled'))
      setResolving(null)
      setNotes('')
      void queryClient.invalidateQueries({ queryKey: ['incidents'] })
      void queryClient.invalidateQueries({ queryKey: ['incident-threads'] })
      void queryClient.invalidateQueries({ queryKey: ['routes'] })
    },
  })
  if (incidents.length === 0) {
    return null
  }
  const vehicleOf = new Map(routes.map((route) => [route.id, route.vehicleName]))
  return (
    <section className="stack-tight incidents" id={INCIDENTS_ID}>
      <h3>
        <TriangleAlert />
        {tr('Incidentes abiertos', 'Open incidents')}
      </h3>
      <ul className="issue-list">
        {incidents.map((incident) => (
          <li key={incident.id} className="card compact">
            <strong>{INCIDENT_KINDS[incident.kind] ?? incident.kind}</strong>
            <small className="muted">
              {vehicleOf.get(incident.routeId) ?? tr('Ruta', 'Route')} · {dateTime(incident.reportedAt)}
            </small>
            {incident.description && <p>{incident.description}</p>}
            {/* Who only reads has nothing to open while nobody wrote */}
            {(canPlan(session.role) || incident.messages > 0) && (
              <button
                type="button"
                className="link"
                style={{ justifyContent: 'flex-start' }}
                aria-expanded={talking === incident.id}
                onClick={() => setTalking(talking === incident.id ? null : incident.id)}
              >
                <MessagesSquare />
                {incident.messages === 0
                  ? tr('Escribir al chofer', 'Write to the driver')
                  : tr(`Conversación (${incident.messages})`, `Conversation (${incident.messages})`)}
                  {incident.awaitingOffice && <Badge tone="warning">{tr('Espera respuesta', 'Awaiting reply')}</Badge>}
              </button>
            )}
            {talking === incident.id && <IncidentThread incidentId={incident.id} canWrite={canPlan(session.role)} />}
            {canPlan(session.role) &&
              (resolving === incident.id ? (
                <div className="stack-tight">
                  <Field label={tr('Cómo se atendió', 'How it was handled')}>
                    <input value={notes} onChange={(event) => setNotes(event.target.value)} maxLength={500} />
                  </Field>
                  <ErrorMessage error={resolve.error} />
                  <div className="actions">
                    <button type="button" className="secondary sm" onClick={() => setResolving(null)}>
                      {tr('Cancelar', 'Cancel')}
                    </button>
                    <button type="button" className="sm" disabled={resolve.isPending} onClick={() => resolve.mutate(incident.id)}>
                      {resolve.isPending ? <ButtonSpinner /> : <CircleCheck />}
                      {tr('Marcar atendido', 'Mark handled')}
                    </button>
                  </div>
                </div>
              ) : (
                <button type="button" className="secondary sm" style={{ alignSelf: 'flex-start' }} onClick={() => setResolving(incident.id)}>
                  {tr('Atender', 'Handle')}
                </button>
              ))}
          </li>
        ))}
      </ul>
    </section>
  )
}

const ALERT_ICON: Record<AlertKind, LucideIcon> = {
  RUNNING_LATE: Clock,
  OFF_ROUTE: RouteIcon,
  OUTSIDE_GEOFENCE: MapPinOff,
  STOP_FAILED: PackageX,
  CUSTOMER_REQUEST: MessageSquareText,
  VEHICLE_CHECK: Wrench,
}

function alertDetail(alert: AlertView): string {
  switch (alert.kind) {
    case 'RUNNING_LATE':
      return tr(
        `${alert.customerName ?? 'Una parada'} recibiría ${alert.minutesLate ?? 0} min después de su horario`,
        `${alert.customerName ?? 'A stop'} would be served ${alert.minutesLate ?? 0} min after its window`,
      )
    case 'OFF_ROUTE':
      return tr(
        `A ${((alert.distanceMeters ?? 0) / 1000).toFixed(1)} km de la ruta planeada${alert.customerName ? `, rumbo a ${alert.customerName}` : ''}`,
        `${((alert.distanceMeters ?? 0) / 1000).toFixed(1)} km off the planned route${alert.customerName ? `, heading to ${alert.customerName}` : ''}`,
      )
    case 'OUTSIDE_GEOFENCE':
      return tr(
        `${alert.customerName ?? 'La entrega'} se registró lejos del cliente`,
        `${alert.customerName ?? 'The delivery'} was recorded far from the customer`,
      )
    case 'STOP_FAILED':
      return `${alert.customerName ?? tr('Una parada', 'A stop')}: ${FAILURE_REASONS[alert.reason ?? ''] ?? alert.reason ?? tr('sin motivo', 'no reason')}`
    case 'CUSTOMER_REQUEST': {
      const what = CUSTOMER_REQUEST[alert.reason as CustomerRequestKind] ?? tr('escribió', 'wrote')
      return `${alert.customerName ?? tr('El cliente', 'The customer')} ${what}${alert.detail ? `: ${alert.detail}` : ''}`
    }
    case 'VEHICLE_CHECK': {
      const items = (alert.reason ?? '').split(',').filter(Boolean).map((item) => CHECK_ITEMS[item] ?? item)
      return `${tr('Salió con fallas', 'Left with faults')}: ${items.join(', ') || tr('sin detalle', 'no detail')}${alert.detail ? ` · ${alert.detail}` : ''}`
    }
  }
}

/**
 * What the server noticed on the street: late stops, detours, deliveries away from the customer and failed stops.
 */
function Alerts({ alerts, onSelect }: { alerts: AlertView[]; onSelect: (routeId: string) => void }) {
  const session = useSession()
  const queryClient = useQueryClient()
  const acknowledge = useMutation({
    // Seeing twice changes nothing on the server, so retrying a partial group is safe
    mutationFn: (ids: string[]) => Promise.all(ids.map((id) => alertsApi.acknowledge(id))),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['alerts'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-requests'] })
    },
  })
  if (alerts.length === 0) {
    return null
  }
  // One line per late or detoured route, those still waiting first
  const groups = groupAlerts(alerts)
  return (
    <section className="stack-tight incidents" id={ALERTS_ID}>
      <h3>
        <Bell />
        {tr('Alertas', 'Alerts')}
      </h3>
      <ul className="alert-list">
        {groups.map((group) => {
          const alert = group.shown
          const Icon = ALERT_ICON[alert.kind]
          const waiting = group.pending.length > 0
          const earlier = group.alerts.length - 1
          return (
            <li key={group.key} className={`card compact alert-item${waiting ? '' : ' seen'}`}>
              <span className={alert.kind === 'STOP_FAILED' ? 'alert-mark danger' : 'alert-mark'}>
                <Icon />
              </span>
              <div className="stack-tight">
                <button type="button" className="link" style={{ justifyContent: 'flex-start' }} onClick={() => onSelect(alert.routeId)}>
                  <strong>
                    {ALERT_KIND[alert.kind]} · {alert.vehicleName}
                  </strong>
                </button>
                <small>{alertDetail(alert)}</small>
                <small className="muted">
                  {timeOf(alert.createdAt)}
                  {earlier > 0 &&
                    tr(
                      ` · ${earlier} aviso${earlier === 1 ? '' : 's'} anterior${earlier === 1 ? '' : 'es'} de esta ruta`,
                      ` · ${earlier} earlier alert${earlier === 1 ? '' : 's'} on this route`,
                    )}
                  {!waiting &&
                    alert.resolvedAt &&
                    !alert.acknowledgedAt &&
                    tr(` · se cerró sola a las ${timeOf(alert.resolvedAt)}`, ` · closed by itself at ${timeOf(alert.resolvedAt)}`)}
                </small>
                {alert.kind === 'CUSTOMER_REQUEST' && alert.requestId && (
                  <CustomerReply requestId={alert.requestId} reply={alert.reply} canWrite={canPlan(session.role)} />
                )}
                {waiting && canPlan(session.role) && (
                  <button
                    type="button"
                    className="secondary sm"
                    style={{ alignSelf: 'flex-start' }}
                    disabled={acknowledge.isPending}
                    onClick={() => acknowledge.mutate(group.pending.map((pending) => pending.id))}
                  >
                    <Check />
                    {tr('Visto', 'Seen')}
                  </button>
                )}
              </div>
            </li>
          )
        })}
      </ul>
    </section>
  )
}

// A position older than the one on the map for its route keeps the map's, with the newer route status
function newer(position: VehiclePosition, known: VehiclePosition | undefined): VehiclePosition {
  const older =
    known?.recordedAt &&
    position.recordedAt &&
    new Date(position.recordedAt).getTime() < new Date(known.recordedAt).getTime()
  return older && known ? { ...known, routeStatus: position.routeStatus } : position
}

/** The day's positions as read, except where a live one already on the map is newer. */
function newestPositions(read: VehiclePosition[], current: VehiclePosition[] | undefined): VehiclePosition[] {
  const known = new Map((current ?? []).map((position) => [position.routeId, position]))
  return read.map((position) => newer(position, known.get(position.routeId)))
}

/** One live position on the map, unless the map already has a newer one for its route. */
function withPosition(position: VehiclePosition, current: VehiclePosition[] | undefined): VehiclePosition[] {
  const list = current ?? []
  return list.some((p) => p.routeId === position.routeId)
    ? list.map((p) => (p.routeId === position.routeId ? newer(position, p) : p))
    : [...list, position]
}
