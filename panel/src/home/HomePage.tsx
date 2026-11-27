import { useQuery } from '@tanstack/react-query'
import {
  Activity,
  ArrowRight,
  CircleCheck,
  FileUp,
  MapPinned,
  Package,
  Route,
  ShieldAlert,
  Star,
  TriangleAlert,
  Truck,
  Wallet,
  Workflow,
} from 'lucide-react'
import { Link } from 'react-router'
import { customers, dispatch, notifications, orders, plans } from '../api/endpoints'
import { useProfile, useSession } from '../api/session'
import type { RatingView, RouteSummary, ScenarioSummary } from '../api/types'
import { Badge, EmptyState, ErrorMessage, Meter, Skeleton, StatCard } from '../components/ui'
import { addDays, dateTime, distance, longDate, money, today } from '../lib/format'
import { canPlan, INCIDENT_KINDS, ROUTE_STATUS, ROUTE_TONE, SCENARIO_STATUS } from '../lib/labels'
import { RatingList } from '../notifications/NotificationsPage'
import { SCENARIO_TONE } from '../planner/PlansPage'
import { locale, tr } from '../lib/i18n'
import './home.css'

function greeting(hour: number): string {
  return hour < 12
    ? tr('Buenos días', 'Good morning')
    : hour < 19
      ? tr('Buenas tardes', 'Good afternoon')
      : tr('Buenas noches', 'Good evening')
}

/**
 * Where the operation stands at a glance: today's trucks on the street, tomorrow's plan, and what needs attention.
 */
export function HomePage() {
  const session = useSession()
  const profile = useProfile()
  const editable = canPlan(session.role)
  const day = today()
  const tomorrow = addDays(day, 1)

  const routes = useQuery({
    queryKey: ['routes', day],
    queryFn: () => dispatch.routes(day),
  })
  const incidents = useQuery({
    queryKey: ['incidents', day],
    queryFn: () => dispatch.incidents(day, 'OPEN'),
  })
  const scenarios = useQuery({
    queryKey: ['plans', tomorrow],
    queryFn: () => plans.list(tomorrow),
  })
  const pending = useQuery({
    queryKey: ['orders', tomorrow, 'PENDING', 'count'],
    queryFn: () => orders.search({ date: tomorrow, status: 'PENDING', page: 0, size: 1 }),
  })
  const review = useQuery({
    queryKey: ['review'],
    queryFn: () => customers.review(200),
    enabled: editable,
  })
  const ratings = useQuery({
    queryKey: ['ratings', day],
    queryFn: () => notifications.ratings(day),
  })

  const list = routes.data ?? []
  const totals = list.reduce(
    (sum, route) => ({
      stops: sum.stops + route.stopsTotal,
      closed: sum.closed + route.stopsTotal - route.stopsOpen,
      delivered: sum.delivered + route.stopsDelivered,
      failed: sum.failed + route.stopsFailed,
      started: sum.started + (route.status !== 'ASSIGNED' ? 1 : 0),
      done: sum.done + (route.status === 'COMPLETED' ? 1 : 0),
    }),
    { stops: 0, closed: 0, delivered: 0, failed: 0, started: 0, done: 0 },
  )
  const openIncidents = incidents.data?.length ?? 0
  const pendingOrders = pending.data?.total
  const published = scenarios.data?.find((scenario) => scenario.status === 'PUBLISHED')
  const firstName = profile.data?.displayName.split(/\s+/)[0]
  const loading = (value: unknown) => (value === undefined ? <Skeleton width={64} height={28} /> : null)

  return (
    <section className="page">
      <header className="hero">
        <div>
          <p className="page-eyebrow capitalize">{longDate(day)}</p>
          <h1>
            {greeting(new Date().getHours())}
            {firstName ? `, ${firstName}` : ''}
          </h1>
          <p className="page-description">
            {tr('Así va la operación de hoy y lo que falta para mañana.', 'How today’s operation is going and what is left for tomorrow.')}
          </p>
        </div>
        <div className="actions">
          <Link to="/monitoreo" className="button secondary">
            <Activity />
            {tr('Monitoreo en vivo', 'Live monitoring')}
          </Link>
          {editable && (
            <Link to={`/planes?fecha=${tomorrow}`} className="button">
              <Workflow />
              {tr('Planificar mañana', 'Plan tomorrow')}
            </Link>
          )}
        </div>
      </header>

      {editable && (
        <section>
          <div className="section-title">
            <h2>{tr('Accesos rápidos', 'Shortcuts')}</h2>
          </div>
          <div className="quick-actions">
            <QuickAction
              to={`/planes?fecha=${tomorrow}`}
              icon={Workflow}
              title={tr('Nuevo escenario', 'New scenario')}
              text={tr('Optimiza las rutas de mañana', 'Optimize tomorrow’s routes')}
            />
            <QuickAction
              to={`/pedidos?fecha=${tomorrow}`}
              icon={FileUp}
              title={tr('Importar pedidos', 'Import orders')}
              text={tr('CSV o Excel con vista previa', 'CSV or Excel with a preview')}
            />
            <QuickAction
              to="/flota?vista=disponibilidad"
              icon={Truck}
              title={tr('Vehículos del día', 'Vehicles of the day')}
              text={tr('Quién sale y con qué chofer', 'Who goes out and with which driver')}
            />
            <QuickAction
              to="/clientes?vista=revisar"
              icon={MapPinned}
              title={tr('Ubicar clientes', 'Locate customers')}
              text={tr('Confirma puntos en el mapa', 'Confirm points on the map')}
            />
          </div>
        </section>
      )}

      <div className="stats four">
        <StatCard
          label={tr('Rutas en la calle', 'Routes on the road')}
          icon={Truck}
          value={loading(routes.data) ?? totals.started}
          unit={routes.data && tr(`de ${list.length}`, `of ${list.length}`)}
          meter={{ value: totals.started, max: list.length || 1 }}
          foot={
            routes.data &&
            (list.length === 0
              ? tr('Sin rutas publicadas hoy', 'No routes published today')
              : tr(`${totals.done} terminadas`, `${totals.done} finished`))
          }
          to="/monitoreo"
        />
        <StatCard
          label={tr('Paradas cerradas', 'Closed stops')}
          icon={CircleCheck}
          tone="success"
          value={loading(routes.data) ?? totals.closed}
          unit={routes.data && tr(`de ${totals.stops}`, `of ${totals.stops}`)}
          meter={{
            value: totals.closed,
            max: totals.stops || 1,
            tone: 'success',
          }}
          foot={
            routes.data &&
            (totals.failed > 0 ? (
              <span className="text-danger">{tr(`${totals.failed} sin entregar`, `${totals.failed} not delivered`)}</span>
            ) : (
              tr(`${totals.delivered} entregadas`, `${totals.delivered} delivered`)
            ))
          }
          delay={40}
          to="/monitoreo"
        />
        <StatCard
          label={tr('Por planificar mañana', 'To plan tomorrow')}
          icon={Package}
          tone={pendingOrders ? 'warning' : 'info'}
          value={loading(pendingOrders) ?? pendingOrders!.toLocaleString(locale)}
          foot={tr('Ver pedidos pendientes', 'See pending orders')}
          delay={80}
          to={`/pedidos?fecha=${tomorrow}&estado=PENDING`}
        />
        <StatCard
          label={tr('Incidentes abiertos', 'Open incidents')}
          icon={TriangleAlert}
          tone={openIncidents > 0 ? 'danger' : 'success'}
          value={loading(incidents.data) ?? openIncidents}
          foot={
            openIncidents > 0
              ? tr('Requieren atención del despachador', 'They need the dispatcher’s attention')
              : tr('Todo en orden por ahora', 'All in order for now')
          }
          delay={120}
          to={openIncidents > 0 ? '/monitoreo#incidentes' : '/monitoreo'}
        />
      </div>

      <ErrorMessage error={routes.error ?? scenarios.error ?? pending.error} />

      <div className="dash-grid">
        <div className="stack">
          <section className="card flush">
            <header className="card-header">
              <div>
                <h2>
                  <Truck />
                  {tr('Rutas de hoy', 'Today’s routes')}
                </h2>
                <p>{tr('Avance de cada camión; abre una para verla en el mapa.', 'Progress of each truck; open one to see it on the map.')}</p>
              </div>
              <Link to="/monitoreo" className="button ghost sm">
                {tr('Ver todo', 'See all')} <ArrowRight />
              </Link>
            </header>
            {routes.isPending ? (
              <RowSkeletons />
            ) : list.length === 0 ? (
              <EmptyState icon={Route} title={tr('No hay rutas publicadas para hoy', 'No routes published for today')}>
                {tr(
                  'Publica un escenario para que los choferes vean su ruta en el teléfono.',
                  'Publish a scenario so drivers see their route on their phone.',
                )}
              </EmptyState>
            ) : (
              <ul className="list scroll-list">
                {list.map((route) => (
                  <li key={route.id}>
                    <RouteRow route={route} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className="card flush">
            <header className="card-header">
              <div>
                <h2>
                  <ShieldAlert />
                  {tr('Requiere atención', 'Needs attention')}
                </h2>
              </div>
            </header>
            <AttentionList
              incidents={incidents.data ?? []}
              reviewCount={editable ? (review.data?.total ?? 0) : 0}
              routes={list}
              loading={incidents.isPending}
            />
          </section>
        </div>

        <div className="stack">
          <section className="card flush">
            <header className="card-header">
              <div>
                <h2>
                  <Route />
                  {tr('Plan de mañana', 'Tomorrow’s plan')}
                </h2>
                <p className="capitalize">{longDate(tomorrow)}</p>
              </div>
              {published ? (
                <Badge tone="success">{tr('Publicado', 'Published')}</Badge>
              ) : (
                <Badge tone="warning">{tr('Sin publicar', 'Not published')}</Badge>
              )}
            </header>
            {scenarios.isPending ? (
              <RowSkeletons rows={2} />
            ) : (scenarios.data ?? []).length === 0 ? (
              <EmptyState
                icon={Workflow}
                title={tr('Aún no hay escenarios', 'No scenarios yet')}
                compact
                action={
                  editable && (
                    <Link to={`/planes?fecha=${tomorrow}`} className="button sm">
                      {tr('Crear escenario', 'Create scenario')}
                    </Link>
                  )
                }
              >
                {tr('Crea uno con los pedidos pendientes y los vehículos que salen.', 'Create one with the pending orders and the vehicles going out.')}
              </EmptyState>
            ) : (
              <ul className="list">
                {scenarios.data!.slice(0, 5).map((scenario) => (
                  <li key={scenario.id}>
                    <ScenarioRow scenario={scenario} />
                  </li>
                ))}
              </ul>
            )}
          </section>

          <ServiceCard routes={list} ratings={ratings.data} />
        </div>
      </div>
    </section>
  )
}

function RouteRow({ route }: { route: RouteSummary }) {
  const closed = route.stopsTotal - route.stopsOpen
  return (
    <Link to={`/monitoreo/rutas/${route.id}`} className="list-row">
      <span className="list-icon">
        <Truck />
      </span>
      <span className="grow">
        <strong>
          {route.vehicleName}
          {route.plate && <span className="muted"> · {route.plate}</span>}
        </strong>
        <small>
          {route.driverName ?? tr('Sin chofer', 'No driver')}
          {route.nextStopName && route.status === 'STARTED' && tr(` · sigue ${route.nextStopName}`, ` · next ${route.nextStopName}`)}
          {route.plannedDistanceMeters > 0 && ` · ${distance(route.plannedDistanceMeters)}`}
        </small>
      </span>
      <span className="stack-tight end desktop-only" style={{ width: 130 }}>
        <small className="num">
          {tr(`${closed} de ${route.stopsTotal} paradas`, `${closed} of ${route.stopsTotal} stops`)}
        </small>
        <Meter
          value={closed}
          max={route.stopsTotal || 1}
          tone={route.stopsFailed > 0 ? 'warning' : 'success'}
          label={tr('Paradas cerradas', 'Closed stops')}
        />
      </span>
      <Badge tone={ROUTE_TONE[route.status]}>{ROUTE_STATUS[route.status]}</Badge>
    </Link>
  )
}

/** What the day brought in and what customers said about it. */
function ServiceCard({ routes, ratings }: { routes: RouteSummary[]; ratings: RatingView[] | undefined }) {
  const currency = routes[0]?.currency ?? 'MXN'
  const cash = routes.reduce((sum, route) => sum + route.cashCollectedCents, 0)
  const counted = routes.filter((route) => route.cashCountedCents !== null)
  const short = counted.reduce((sum, route) => sum + route.cashCollectedCents - (route.cashCountedCents ?? 0), 0)
  const rated = ratings ?? []
  const average = rated.length ? rated.reduce((sum, rating) => sum + rating.score, 0) / rated.length : null
  const comments = rated.filter((rating) => rating.comment).slice(0, 3)
  return (
    <section className="card flush">
      <header className="card-header">
        <div>
          <h2>
            <Wallet />
            {tr('Cobranza y servicio', 'Collections and service')}
          </h2>
          <p>{tr('Efectivo de las rutas y lo que dicen las tiendas.', 'Cash from the routes and what the stores say.')}</p>
        </div>
        <Link to="/avisos" className="button ghost sm">
          {tr('Avisos', 'Notices')} <ArrowRight />
        </Link>
      </header>
      <div className="service-figures">
        <div>
          <small>{tr('Efectivo cobrado', 'Cash collected')}</small>
          <strong className="num">{money(cash, currency)}</strong>
          <span className={short > 0 ? 'text-danger' : 'muted'}>
            {counted.length === 0
              ? tr('Sin cortes de caja todavía', 'No cash counts yet')
              : short > 0
                ? tr(
                    `Faltan ${money(short, currency)} en ${counted.length} corte(s)`,
                    `${money(short, currency)} short in ${counted.length} cash count(s)`,
                  )
                : tr(`${counted.length} corte(s) de caja cuadrados`, `${counted.length} cash count(s) balanced`)}
          </span>
        </div>
        <div>
          <small>{tr('Calificación', 'Rating')}</small>
          <strong className="num">
            {average === null ? '—' : average.toFixed(1)}
            {average !== null && <Star className="star-inline" />}
          </strong>
          <span className="muted">
            {rated.length === 0
              ? tr('Aún sin calificaciones', 'No ratings yet')
              : tr(`${rated.length} tienda(s) calificaron hoy`, `${rated.length} store(s) rated today`)}
          </span>
        </div>
      </div>
      {comments.length > 0 && <RatingList ratings={comments} />}
    </section>
  )
}

function ScenarioRow({ scenario }: { scenario: ScenarioSummary }) {
  return (
    <Link to={`/planes/${scenario.id}`} className="list-row">
      <span className="grow">
        <strong>{scenario.name}</strong>
        <small>
          {scenario.kpis
            ? tr(
                `${scenario.kpis.assignedOrders} de ${scenario.orders} pedidos · ${scenario.kpis.vehiclesUsed} vehículos · ${distance(scenario.kpis.distanceMeters)}`,
                `${scenario.kpis.assignedOrders} of ${scenario.orders} orders · ${scenario.kpis.vehiclesUsed} vehicles · ${distance(scenario.kpis.distanceMeters)}`,
              )
            : tr(`${scenario.orders} pedidos · ${scenario.vehicles} vehículos`, `${scenario.orders} orders · ${scenario.vehicles} vehicles`)}
        </small>
      </span>
      <Badge tone={SCENARIO_TONE[scenario.status]}>{SCENARIO_STATUS[scenario.status]}</Badge>
    </Link>
  )
}

function AttentionList({
  incidents,
  reviewCount,
  routes,
  loading,
}: {
  incidents: {
    id: string
    kind: string
    routeId: string
    reportedAt: string
  }[]
  reviewCount: number
  routes: RouteSummary[]
  loading: boolean
}) {
  if (loading) {
    return <RowSkeletons rows={2} />
  }
  const vehicleOf = new Map(routes.map((route) => [route.id, route.vehicleName]))
  const outside = routes.reduce((sum, route) => sum + route.outsideGeofence, 0)
  if (incidents.length === 0 && reviewCount === 0 && outside === 0) {
    return (
      <EmptyState icon={CircleCheck} tone="success" title={tr('Nada pendiente', 'Nothing pending')} compact>
        {tr('Sin incidentes abiertos ni ubicaciones por revisar.', 'No open incidents or locations to review.')}
      </EmptyState>
    )
  }
  return (
    <ul className="list">
      {incidents.slice(0, 4).map((incident) => (
        <li key={incident.id}>
          <Link to={`/monitoreo/rutas/${incident.routeId}`} className="list-row">
            <span className="stat-icon danger">
              <TriangleAlert />
            </span>
            <span className="grow">
              <strong>{INCIDENT_KINDS[incident.kind] ?? incident.kind}</strong>
              <small>
                {vehicleOf.get(incident.routeId) ?? tr('Ruta', 'Route')} · {dateTime(incident.reportedAt)}
              </small>
            </span>
            <ArrowRight size={16} className="muted" />
          </Link>
        </li>
      ))}
      {outside > 0 && (
        <li>
          <Link to="/monitoreo" className="list-row">
            <span className="stat-icon warning">
              <ShieldAlert />
            </span>
            <span className="grow">
              <strong>{tr(`${outside} entrega(s) fuera de zona`, `${outside} delivery(ies) outside the zone`)}</strong>
              <small>{tr('Revisa la evidencia de cada una', 'Check the evidence of each one')}</small>
            </span>
            <ArrowRight size={16} className="muted" />
          </Link>
        </li>
      )}
      {reviewCount > 0 && (
        <li>
          <Link to="/clientes?vista=revisar" className="list-row">
            <span className="stat-icon warning">
              <MapPinned />
            </span>
            <span className="grow">
              <strong>{tr(`${reviewCount} ubicación(es) por confirmar`, `${reviewCount} location(s) to confirm`)}</strong>
              <small>{tr('Clientes sin punto o con punto dudoso', 'Customers with no point or a doubtful one')}</small>
            </span>
            <ArrowRight size={16} className="muted" />
          </Link>
        </li>
      )}
    </ul>
  )
}

function QuickAction({ to, icon: Icon, title, text }: { to: string; icon: typeof Truck; title: string; text: string }) {
  return (
    <Link to={to} className="quick-action">
      <span className="stat-icon">
        <Icon />
      </span>
      <span>
        <strong>{title}</strong>
        <small>{text}</small>
      </span>
      <ArrowRight />
    </Link>
  )
}

function RowSkeletons({ rows = 4 }: { rows?: number }) {
  return (
    <ul className="list" aria-hidden>
      {Array.from({ length: rows }, (_, index) => (
        <li key={index} className="list-row">
          <Skeleton width={34} height={34} />
          <span className="grow stack-tight">
            <Skeleton width="45%" />
            <Skeleton width="70%" height={10} />
          </span>
        </li>
      ))}
    </ul>
  )
}
