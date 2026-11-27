import { useQuery, useQueryClient } from '@tanstack/react-query'
import {
  ArrowLeft,
  CircleCheck,
  Clock,
  Gauge,
  MapPin,
  MoreHorizontal,
  Navigation,
  PackageCheck,
  PackageX,
  Phone,
  Route as RouteIcon,
  Timer,
  TriangleAlert,
  Truck,
  UserRound,
  Wallet,
} from 'lucide-react'
import { useEffect, useMemo, useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { dispatch, plans, tracking } from '../api/endpoints'
import { followEvents } from '../api/sse'
import type { RouteDetail, RouteSummary, RouteTracking, StopEtaView, StopView, VehiclePosition } from '../api/types'
import { DownloadButton } from '../components/DownloadButton'
import { Badge, Empty, ErrorMessage, Spinner } from '../components/ui'
import { breakLabel, breakTotal, distance, duration, longDate, money } from '../lib/format'
import { ChangesBadge } from './ChangesBadge'
import { FAILURE_REASONS, ROUTE_STATUS, ROUTE_TONE, STOP_STATUS, STOP_TONE } from '../lib/labels'
import { LiveMap, isStale } from './LiveMap'
import { filterStops, isOpen, minutesOffPlan, timeBreakdown, timeOf, windowText, type StopFilter } from './route-stats'
import { StopDetail } from './StopDetail'
import { CloseRouteButton } from './OfficeClose'
import { RedistributeButton } from './RedistributeDialog'
import { ReoptimizeRouteButton } from './ReoptimizeDialog'
import './route-page.css'
import { tr } from '../lib/i18n'

/**
 * One truck's day on a page: how the route is going against the plan, its stops in order with their window and
 * estimate, the map, and how the planned time splits. A stop opens its full delivery detail.
 */
export function RoutePage() {
  const { id = '' } = useParams()
  const [params, setParams] = useSearchParams()
  const queryClient = useQueryClient()
  const [live, setLive] = useState(false)
  const [filter, setFilter] = useState<StopFilter>('all')
  const openStop = params.get('parada')

  const detail = useQuery({ queryKey: ['route', id], queryFn: () => dispatch.route(id) })
  const trace = useQuery({ queryKey: ['tracking-route', id], queryFn: () => tracking.route(id) })
  const date = detail.data?.summary.serviceDate
  const routes = useQuery({ queryKey: ['routes', date], queryFn: () => dispatch.routes(date!), enabled: Boolean(date) })

  // Live: positions move the truck, route changes reload the stops, new estimates reload the trace
  useEffect(() => {
    if (!date) {
      return
    }
    const controller = new AbortController()
    void followEvents(
      tracking.eventsPath(date),
      (event) => {
        setLive(true)
        // 'ready' arrives on connect and carries no route; only these three name one
        if (event.event !== 'route' && event.event !== 'position' && event.event !== 'eta') {
          return
        }
        let change: { routeId?: string }
        try {
          change = JSON.parse(event.data) as { routeId?: string }
        } catch {
          return
        }
        if (change.routeId !== id) {
          return
        }
        if (event.event === 'route') {
          void queryClient.invalidateQueries({ queryKey: ['route', id] })
          void queryClient.invalidateQueries({ queryKey: ['routes', date] })
        }
        void queryClient.invalidateQueries({ queryKey: ['tracking-route', id] })
      },
      controller.signal,
      () => setLive(false),
    )
    return () => controller.abort()
  }, [date, id, queryClient])

  const select = (stopId: string | null) => {
    const next = new URLSearchParams(params)
    if (stopId) {
      next.set('parada', stopId)
    } else {
      next.delete('parada')
    }
    setParams(next, { replace: true })
  }

  if (detail.isPending) {
    return <Spinner label={tr('Cargando la ruta…', 'Loading the route…')} />
  }
  if (!detail.data) {
    return (
      <section className="page">
        <BackLink />
        <ErrorMessage error={detail.error} />
      </section>
    )
  }

  const route = detail.data.summary
  const stop = openStop ? detail.data.stops.find((candidate) => candidate.id === openStop) : undefined
  return (
    <section className="page route-page">
      <RouteHeader route={route} live={live} />
      <div className="rp-grid">
        <div className="rp-main">
          <Overview detail={detail.data} trace={trace.data} />
          <StopList
            detail={detail.data}
            etas={trace.data?.stops ?? []}
            filter={filter}
            onFilter={setFilter}
            selected={openStop}
            onSelect={select}
          />
        </div>
        <div className="rp-side">
          <div className="rp-map">
            <LiveMap
              positions={trace.data?.position ? [trace.data.position] : []}
              selected={id}
              detail={detail.data}
              trace={trace.data}
              onSelect={() => undefined}
            />
            <MapLegend />
          </div>
          <TimeCard detail={detail.data} />
        </div>
      </div>
      {stop && (
        <StopDetail
          stop={stop}
          route={route}
          eta={trace.data?.stops.find((eta) => eta.stopId === stop.id)}
          routes={routes.data ?? []}
          onClose={() => select(null)}
        />
      )}
    </section>
  )
}

function BackLink({ date }: { date?: string }) {
  return (
    <Link to={date ? `/monitoreo?fecha=${date}` : '/monitoreo'} className="back-link">
      <ArrowLeft />
      {tr('Monitoreo', 'Monitoring')}
    </Link>
  )
}

function RouteHeader({ route, live }: { route: RouteSummary; live: boolean }) {
  return (
    <header className="rp-header">
      <div className="stack-tight">
        <BackLink date={route.serviceDate} />
        <h1>
          <span className="rp-truck" aria-hidden>
            <Truck />
          </span>
          {route.vehicleName}
          {route.plate && <span className="rp-plate">{route.plate}</span>}
          <Badge tone={ROUTE_TONE[route.status]} live={route.status === 'STARTED' && live}>
            {ROUTE_STATUS[route.status]}
          </Badge>
          {route.onBreakSince && <Badge tone="info">{breakLabel(route)}</Badge>}
          <ChangesBadge route={route} />
        </h1>
        <p className="muted rp-sub">
          <span>
            <UserRound /> {route.driverName ?? tr('Sin chofer', 'No driver')}
          </span>
          <span className="capitalize">{longDate(route.serviceDate)}</span>
          {route.breakSeconds > 0 && (
            <span>
              <Timer /> {tr(`${breakTotal(route.breakSeconds)} de descanso`, `${breakTotal(route.breakSeconds)} of break`)}
            </span>
          )}
          {route.depotName && (
            <span>
              <MapPin /> {tr(`Sale de ${route.depotName}`, `Leaves from ${route.depotName}`)}
            </span>
          )}
        </p>
      </div>
      <div className="actions">
        <ReoptimizeRouteButton route={route} />
        <RedistributeButton route={route} />
        <CloseRouteButton route={route} />
        <DownloadButton
          path={plans.routeSheetPath(route.scenarioId, route.vehicleId)}
          name={tr('hoja-de-ruta.pdf', 'route-sheet.pdf')}
          label={tr('Hoja de ruta', 'Route sheet')}
        />
      </div>
    </header>
  )
}

/** The headline numbers and what is happening right now. */
function Overview({ detail, trace }: { detail: RouteDetail; trace: RouteTracking | undefined }) {
  const route = detail.summary
  const off = minutesOffPlan(route, detail.stops, trace?.stops ?? [])
  const planned = route.plannedStart && route.plannedEnd
    ? (new Date(route.plannedEnd).getTime() - new Date(route.plannedStart).getTime()) / 1000
    : 0
  const closed = route.stopsTotal - route.stopsOpen
  return (
    <section className="card rp-overview">
      <header className="rp-card-head">
        <h2>{tr('Cómo va la ruta', 'How the route is going')}</h2>
        <small className="muted">
          {timeOf(route.plannedStart)} – {timeOf(route.plannedEnd)} {tr('planeado', 'planned')}
        </small>
      </header>
      <dl className="rp-kpis">
        <div>
          <dd>
            {closed}
            <small>/{route.stopsTotal}</small>
          </dd>
          <dt>{tr('Paradas cerradas', 'Stops closed')}</dt>
        </div>
        <div>
          <dd>{distance(route.plannedDistanceMeters)}</dd>
          <dt>{tr('Distancia total', 'Total distance')}</dt>
        </div>
        <div>
          <dd>{duration(planned)}</dd>
          <dt>{tr('Tiempo estimado', 'Estimated time')}</dt>
        </div>
        <div>
          <dd className={off === null ? '' : off > 5 ? 'text-danger' : 'text-success'}>
            {off === null ? '—' : off === 0 ? tr('A tiempo', 'On time') : `${off > 0 ? '+' : '−'}${Math.abs(off)} min`}
          </dd>
          <dt>{route.status === 'COMPLETED' ? tr('Fin vs. plan', 'End vs. plan') : 'vs. plan'}</dt>
        </div>
      </dl>
      <div className="rp-meter" aria-hidden>
        <span className="done" style={{ width: `${pct(route.stopsDelivered, route.stopsTotal)}%` }} />
        <span className="failed" style={{ width: `${pct(route.stopsFailed, route.stopsTotal)}%` }} />
      </div>
      <Situation detail={detail} position={trace?.position} off={off} />
    </section>
  )
}

function pct(value: number, total: number): number {
  return total > 0 ? (value / total) * 100 : 0
}

function Situation({ detail, position, off }: { detail: RouteDetail; position?: VehiclePosition; off: number | null }) {
  const route = detail.summary
  const openIncidents = detail.incidents.filter((incident) => incident.status === 'OPEN').length
  let tone = 'info'
  let icon = <Navigation />
  let title: string
  let text: string
  if (route.status === 'ASSIGNED') {
    title = tr(`Sale a las ${timeOf(route.plannedStart)}`, `Leaves at ${timeOf(route.plannedStart)}`)
    text = tr(
      `${route.stopsTotal} paradas asignadas a ${route.driverName ?? 'sin chofer'}.`,
      `${route.stopsTotal} stops assigned to ${route.driverName ?? 'no driver'}.`,
    )
  } else if (route.status === 'COMPLETED') {
    tone = 'success'
    icon = <CircleCheck />
    title = tr(`Terminó a las ${timeOf(route.completedAt)}`, `Finished at ${timeOf(route.completedAt)}`)
    text = tr(
      `${route.stopsDelivered} entregadas${route.stopsFailed > 0 ? `, ${route.stopsFailed} sin entregar` : ''}.`,
      `${route.stopsDelivered} delivered${route.stopsFailed > 0 ? `, ${route.stopsFailed} not delivered` : ''}.`,
    )
  } else {
    title = route.nextStopName
      ? tr(`Va hacia ${route.nextStopName}`, `Heading to ${route.nextStopName}`)
      : tr('En ruta', 'On the road')
    text = position && isStale(position)
      ? tr(
          'El teléfono del chofer no ha reportado su ubicación en los últimos minutos.',
          'The driver’s phone has not reported its location in the last few minutes.',
        )
      : tr(`${route.stopsOpen} paradas por visitar.`, `${route.stopsOpen} stops to visit.`)
    if (off !== null && off > 5) {
      tone = 'warning'
      icon = <Clock />
      text = tr(`Va ${off} min tarde respecto al plan. ${text}`, `${off} min behind the plan. ${text}`)
    }
  }
  return (
    <div className={`rp-situation ${tone}`}>
      <span className="rp-situation-icon">{icon}</span>
      <div className="grow">
        <strong>{title}</strong>
        <p>{text}</p>
      </div>
      {openIncidents > 0 && (
        <Badge tone="danger">
          <TriangleAlert /> {openIncidents} incidente(s)
        </Badge>
      )}
    </div>
  )
}

function StopList({
  detail,
  etas,
  filter,
  onFilter,
  selected,
  onSelect,
}: {
  detail: RouteDetail
  etas: StopEtaView[]
  filter: StopFilter
  onFilter: (filter: StopFilter) => void
  selected: string | null
  onSelect: (stopId: string) => void
}) {
  const byStop = useMemo(() => new Map(etas.map((eta) => [eta.stopId, eta])), [etas])
  const stops = filterStops(detail.stops, filter)
  const active = detail.stops.filter((stop) => stop.status !== 'CANCELLED')
  const openCount = active.filter(isOpen).length
  const tabs: { key: StopFilter; label: string; count: number }[] = [
    { key: 'all', label: tr('Paradas', 'Stops'), count: active.length },
    { key: 'open', label: tr('Por visitar', 'To visit'), count: openCount },
    { key: 'closed', label: tr('Cerradas', 'Closed'), count: active.length - openCount },
  ]
  const route = detail.summary
  return (
    <section className="card flush rp-stops">
      <div className="tabs rp-tabs" role="tablist">
        {tabs.map((tab) => (
          <button
            key={tab.key}
            type="button"
            role="tab"
            aria-selected={filter === tab.key}
            onClick={() => onFilter(tab.key)}
          >
            {tab.label} <span className="count">{tab.count}</span>
          </button>
        ))}
      </div>
      {stops.length === 0 ? (
        <Empty icon={PackageCheck}>{tr('No hay paradas aquí.', 'No stops here.')}</Empty>
      ) : (
        <ol className="rp-stop-list">
          {stops.map((stop) => (
            <StopRow
              key={stop.id}
              stop={stop}
              eta={byStop.get(stop.id)}
              next={stop.id === route.nextStopId && route.status === 'STARTED'}
              selected={stop.id === selected}
              onSelect={() => onSelect(stop.id)}
            />
          ))}
        </ol>
      )}
      <footer className="rp-stops-foot muted">
        <span>
          <RouteIcon /> {distance(route.plannedDistanceMeters)}
        </span>
        <span>
          <Wallet /> {tr('Cobrado', 'Collected')} {money(route.cashCollectedCents, route.currency)}
        </span>
      </footer>
    </section>
  )
}

/** What to show under "Llegada": the actual time once there, else the live estimate, else the plan. */
function arrival(stop: StopView, eta: StopEtaView | undefined): { label: string; time: string; tone: string } {
  if (stop.completedAt || stop.arrivedAt) {
    const late = stop.plannedArrival && stop.arrivedAt
      ? new Date(stop.arrivedAt).getTime() - new Date(stop.plannedArrival).getTime() > 10 * 60_000
      : false
    return { label: tr('Llegó', 'Arrived'), time: timeOf(stop.arrivedAt ?? stop.completedAt), tone: late ? 'late' : 'ok' }
  }
  if (isOpen(stop) && eta?.eta) {
    return { label: tr('Estimada', 'Estimated'), time: timeOf(eta.eta), tone: eta.late ? 'late' : 'ok' }
  }
  return { label: tr('Planeada', 'Planned'), time: timeOf(stop.plannedArrival), tone: 'plan' }
}

function StopRow({
  stop,
  eta,
  next,
  selected,
  onSelect,
}: {
  stop: StopView
  eta: StopEtaView | undefined
  next: boolean
  selected: boolean
  onSelect: () => void
}) {
  const when = arrival(stop, eta)
  const tone = STOP_TONE[stop.status]
  return (
    <li className={`${selected ? 'selected' : ''}${next ? ' next' : ''}${stop.status === 'CANCELLED' ? ' cancelled' : ''}`}>
      <button type="button" className="rp-stop" onClick={onSelect}>
        <span className={`rp-seq ${tone}`}>
          {stop.status === 'DELIVERED' ? (
            <CircleCheck />
          ) : stop.status === 'FAILED' ? (
            <PackageX />
          ) : (
            stop.sequence
          )}
        </span>
        <span className="rp-stop-main">
          <strong>{stop.customerName}</strong>
          <small className="muted">{stop.address ?? stop.customerCode ?? '—'}</small>
          <span className="rp-stop-tags">
            {next && <Badge tone="info">{tr('Siguiente', 'Next')}</Badge>}
            {stop.status !== 'PENDING' && <Badge tone={tone}>{STOP_STATUS[stop.status]}</Badge>}
            {stop.failureReason && <small className="text-danger">{FAILURE_REASONS[stop.failureReason] ?? stop.failureReason}</small>}
            {stop.proof?.outsideGeofence && !stop.proof.reviewedAt && (
              <Badge tone="warning">{tr('Fuera de zona', 'Outside the zone')}</Badge>
            )}
            {stop.phone && (
              <small className="muted rp-inline">
                <Phone /> {stop.phone}
              </small>
            )}
          </span>
        </span>
        <span className="rp-col">
          <small>{tr('Ventana', 'Window')}</small>
          <span>{windowText(stop)}</span>
        </span>
        <span className="rp-col">
          <small>{when.label}</small>
          <span className={`rp-eta ${when.tone}`}>{when.time}</span>
        </span>
        <span className="rp-col rp-service" title={tr('Tiempo de servicio', 'Service time')}>
          <Timer /> {Math.round(stop.serviceSeconds / 60)} min
        </span>
        <MoreHorizontal className="rp-more" aria-hidden />
      </button>
    </li>
  )
}

function MapLegend() {
  return (
    <div className="map-legend">
      <span>
        <i style={{ background: '#1a7f37' }} /> {tr('Entregada', 'Delivered')}
      </span>
      <span>
        <i style={{ background: '#8c959f' }} /> {tr('Pendiente', 'Pending')}
      </span>
      <span>
        <i style={{ background: '#d1242f' }} /> {tr('No entregada', 'Not delivered')}
      </span>
      <span>
        <i style={{ background: '#8c959f', boxShadow: '0 0 0 2px #d1242f' }} /> {tr('Va tarde', 'Running late')}
      </span>
      <span>
        <i className="line" /> {tr('Recorrido real', 'Actual path')}
      </span>
    </div>
  )
}

const SEGMENTS = [
  { key: 'driving', label: tr('Manejo', 'Driving'), color: 'var(--accent)' },
  { key: 'service', label: tr('En el cliente', 'At the customer'), color: 'var(--success)' },
  { key: 'waiting', label: tr('Espera de horario', 'Waiting for the window'), color: 'var(--warning)' },
] as const

/** How the planned day splits, as a donut, with what the route moves. */
function TimeCard({ detail }: { detail: RouteDetail }) {
  const route = detail.summary
  const time = timeBreakdown(route, detail.stops)
  const active = detail.stops.filter((stop) => stop.status !== 'CANCELLED')
  const pickups = active.filter((stop) => stop.pickup?.some((value) => value > 0)).length
  const due = active.reduce((sum, stop) => sum + stop.amountDueCents, 0)
  // Every payment method counts here, not only cash: the route's summary keeps the cash for the cash count
  const collected = active.reduce((sum, stop) => sum + (stop.proof?.amountCollectedCents ?? 0), 0)
  const radius = 52
  const circumference = 2 * Math.PI * radius
  let offset = 0
  return (
    <section className="card rp-time">
      <header className="rp-card-head">
        <h2>{tr('Resumen del día', 'Day summary')}</h2>
        <small className="muted">
          <Gauge /> {tr('Según el plan', 'Per the plan')}
        </small>
      </header>
      <div className="rp-time-body">
        <ul className="rp-legend">
          {SEGMENTS.map((segment) => (
            <li key={segment.key}>
              <i style={{ background: segment.color }} />
              <span className="grow">{segment.label}</span>
              <strong>{duration(time[segment.key])}</strong>
            </li>
          ))}
          <li className="total">
            <span className="grow">{tr('Total', 'Total')}</span>
            <strong>{duration(time.total)}</strong>
          </li>
        </ul>
        <svg className="rp-donut" viewBox="0 0 140 140" role="img" aria-label={tr(`${active.length} paradas`, `${active.length} stops`)}>
          <circle cx="70" cy="70" r={radius} className="track" />
          {time.total > 0 &&
            SEGMENTS.map((segment) => {
              const length = (time[segment.key] / time.total) * circumference
              const arc = (
                <circle
                  key={segment.key}
                  cx="70"
                  cy="70"
                  r={radius}
                  stroke={segment.color}
                  strokeDasharray={`${Math.max(0, length - 2)} ${circumference}`}
                  strokeDashoffset={-offset}
                  transform="rotate(-90 70 70)"
                />
              )
              offset += length
              return arc
            })}
          <text x="70" y="68" className="big">
            {active.length}
          </text>
          <text x="70" y="88" className="small">
            paradas
          </text>
        </svg>
        <ul className="rp-counts">
          <li>
            <PackageCheck /> <strong>{route.stopsDelivered}</strong> {tr('entregadas', 'delivered')}
          </li>
          <li>
            <PackageX /> <strong>{route.stopsFailed}</strong> {tr('sin entregar', 'not delivered')}
          </li>
          {pickups > 0 && (
            <li>
              <RouteIcon /> <strong>{pickups}</strong> {tr('con recolección', 'with pickup')}
            </li>
          )}
          <li>
            <Wallet /> <strong>{money(collected, route.currency)}</strong> {tr('cobrado de', 'collected of')}{' '}
            {money(due, route.currency)}
          </li>
        </ul>
      </div>
    </section>
  )
}
