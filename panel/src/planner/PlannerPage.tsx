import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Archive,
  ArrowRightLeft,
  CalendarClock,
  ChevronRight,
  CircleCheck,
  Clock,
  Gauge,
  MapPinOff,
  Package,
  Route,
  Send,
  ShieldAlert,
  ShieldCheck,
  Workflow,
  Square,
  Timer,
  Truck,
  Undo2,
} from 'lucide-react'
import { useMemo, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import { plans } from '../api/endpoints'
import { useOrganization, useSession } from '../api/session'
import type { Kpis, ScenarioDetail, ScenarioSummary } from '../api/types'
import { DownloadButton } from '../components/DownloadButton'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, Empty, ErrorMessage, Spinner } from '../components/ui'
import { longDate } from '../lib/format'
import { canPlan, SCENARIO_STATUS, SKILLS, UNASSIGNED_REASONS, VIOLATIONS, WEIGHT_PROFILES } from '../lib/labels'
import { ACTION_DONE, ConfirmDialog } from './ConfirmDialog'
import { DropCard } from './DropCard'
import { Gantt, type GanttDrag } from './Gantt'
import { KpiStrip } from './KpiStrip'
import { MoveStopDialog } from './MoveStopDialog'
import { ChangesBanner, SolvingBanner } from './PlanBanners'
import { SCENARIO_TONE } from './PlansPage'
import { RouteList } from './RouteList'
import { RouteMap, type StopDrag } from './RouteMap'
import { dropHint, ganttTarget, type DropTarget } from './drag-drop'
import { routesOf } from './plan'
import { useLiveProgress } from './use-live-progress'
import { tr } from '../lib/i18n'

export type Panel = 'routes' | 'unassigned' | 'violations'

export function PlannerPage() {
  const { id = '' } = useParams()
  const session = useSession()
  const organization = useOrganization()
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  const toast = useToast()
  const [selected, setSelected] = useState<string | null>(null)
  const [panel, setPanel] = useState<Panel>('routes')
  const [confirm, setConfirm] = useState<'publish' | 'unpublish' | 'archive' | null>(null)
  const [moving, setMoving] = useState<{ visitId: string; initial?: { vehicleId: string; position: number } } | null>(
    null,
  )
  // A stop being dragged on the map, and one let go over a route waiting to be confirmed
  const [dragging, setDragging] = useState<string | null>(null)
  const [dropped, setDropped] = useState<{ visitId: string; target: DropTarget; onSchedule?: boolean } | null>(null)
  const [live, clearLive] = useLiveProgress(id)

  const detail = useQuery({ queryKey: ['plan', id], queryFn: () => plans.get(id) })
  const hasSolution = Boolean(detail.data?.solution)
  const solving = (live?.status ?? detail.data?.summary.status) === 'SOLVING'
  const explanation = useQuery({
    queryKey: ['plan', id, 'explanation'],
    queryFn: () => plans.explanation(id),
    enabled: hasSolution && !solving,
  })
  const geometry = useQuery({
    queryKey: ['plan', id, 'geometry'],
    queryFn: () => plans.geometry(id),
    enabled: hasSolution && !solving,
    staleTime: Infinity,
  })
  // What each place would do to the plan, for the stop being dragged or dropped
  const placing = dragging ?? dropped?.visitId ?? null
  const placements = useQuery({
    queryKey: ['plan', id, 'placements', placing ?? ''],
    queryFn: () => plans.placements(id, placing ?? ''),
    enabled: placing !== null,
    staleTime: 0,
    // What it says only holds for the plan as it is now
    gcTime: 0,
  })

  const refreshAll = () => {
    void queryClient.invalidateQueries({ queryKey: ['plan', id] })
    void queryClient.invalidateQueries({ queryKey: ['plans'] })
  }
  const action = useMutation({
    mutationFn: async (kind: 'solve' | 'stop' | 'publish' | 'unpublish' | 'archive') => {
      if (kind === 'archive') {
        await plans.archive(id)
        return null
      }
      return plans[kind](id)
    },
    onSuccess: (summary: ScenarioSummary | null, kind) => {
      setConfirm(null)
      toast.success(ACTION_DONE[kind])
      // What the action answered is newer than the last event; new events take over again from here
      clearLive()
      if (kind === 'archive') {
        void queryClient.invalidateQueries({ queryKey: ['plans'] })
        void navigate(`/planes?fecha=${detail.data?.summary.serviceDate ?? ''}`)
        return
      }
      if (summary) {
        queryClient.setQueryData<ScenarioDetail>(['plan', id], (current) => (current ? { ...current, summary } : current))
      }
      refreshAll()
    },
  })

  // Fixing stops and routes by hand: answered with the scenario as it is now
  const adjust = useMutation({
    mutationFn: (change: { visitId: string; pinned: boolean } | { vehicleId: string; locked: boolean }) =>
      'visitId' in change
        ? plans.pinStop(id, change.visitId, change.pinned)
        : plans.lockRoute(id, change.vehicleId, change.locked),
    onSuccess: (updated: ScenarioDetail, change) => {
      queryClient.setQueryData(['plan', id], updated)
      void queryClient.invalidateQueries({ queryKey: ['plan', id, 'explanation'] })
      if ('vehicleId' in change) {
        toast.success(
          change.locked ? tr('Ruta fija', 'Route locked') : tr('Ruta suelta', 'Route unlocked'),
          change.locked
            ? tr(
                'Al optimizar de nuevo se queda tal cual: mismas paradas en el mismo orden.',
                'Optimizing again keeps it as it is: same stops in the same order.',
              )
            : tr('Al optimizar de nuevo puede cambiar.', 'Optimizing again may change it.'),
        )
      }
    },
  })

  const refresh = useMutation({
    mutationFn: () => plans.refresh(id),
    onSuccess: (summary) => {
      clearLive()
      void queryClient.invalidateQueries({ queryKey: ['plans'] })
      const optimizing = summary.status === 'SOLVING'
      if (summary.id !== id) {
        toast.success(
          tr('Escenario actualizado creado', 'Updated scenario created'),
          optimizing
            ? tr(
                'Se está optimizando con los pedidos nuevos. Al publicarlo reemplaza al plan actual.',
                'It is being optimized with the new orders. Publishing it replaces the current plan.',
              )
            : tr(
                'Optimízalo cuando termine el otro escenario; al publicarlo reemplaza al plan actual.',
                'Optimize it when the other scenario finishes; publishing it replaces the current plan.',
              ),
        )
        void navigate(`/planes/${summary.id}`)
        return
      }
      toast.success(
        tr('Escenario actualizado con los pedidos del día', 'Scenario updated with the day’s orders'),
        optimizing
          ? tr('Se conserva el plan y se vuelve a optimizar.', 'The plan is kept and optimized again.')
          : tr('Optimízalo cuando termine el otro escenario.', 'Optimize it when the other scenario finishes.'),
      )
      refreshAll()
    },
  })

  // The plans this one would replace on publishing: the one published for the same day and depot, or every one of
  // the day for a plan of all depots. A depot's plan cannot go over a plan of all depots
  const sameDay = useQuery({
    queryKey: ['plans', detail.data?.summary.serviceDate],
    queryFn: () => plans.list(detail.data?.summary.serviceDate ?? ''),
    enabled: confirm === 'publish' && Boolean(detail.data),
  })
  const depotId = detail.data?.summary.depotId ?? null
  const publishedOthers = (sameDay.data ?? []).filter((other) => other.status === 'PUBLISHED' && other.id !== id)
  const replaces = publishedOthers.filter((other) => depotId === null || other.depotId === depotId)
  const blockedBy = depotId === null ? undefined : publishedOthers.find((other) => other.depotId === null)
  // Once a driver started one of its routes, only the ones still in the depot are replaced
  const replacesChanges = useQuery({
    queryKey: ['plan', replaces[0]?.id, 'changes'],
    queryFn: () => plans.changes(replaces[0]?.id ?? ''),
    enabled: replaces.length === 1,
  })

  // Once a driver started a route of the published plan it can no longer be withdrawn
  const ownChanges = useQuery({
    queryKey: ['plan', id, 'changes'],
    queryFn: () => plans.changes(id),
    enabled: detail.data?.summary.status === 'PUBLISHED',
    refetchInterval: 60_000,
  })

  const routes = useMemo(() => (detail.data ? routesOf(detail.data) : []), [detail.data])

  if (detail.isPending) {
    return <Spinner />
  }
  if (!detail.data) {
    return <ErrorMessage error={detail.error} />
  }

  const { summary, problem, solution } = detail.data
  const status = live?.status ?? summary.status
  const kpis: Kpis | null = live?.kpis ?? solution?.kpis ?? summary.kpis
  const feasible = live ? live.feasible : summary.feasible
  const editable = canPlan(session.role)
  const adjustable = editable && status === 'DRAFT' && hasSolution && !solving
  const currency = organization?.currency ?? 'MXN'
  const vehicleName = (vehicleId: string | null) =>
    problem.shifts.find((shift) => shift.vehicleId === vehicleId)?.vehicleName ?? '—'
  const visitName = (visitId: string | null) =>
    problem.visits.find((visit) => visit.id === visitId)?.customerName ?? '—'
  const unassignedCount = explanation.data?.unassigned.length ?? summary.skippedOrders
  const stopDrag: StopDrag | undefined = adjustable
    ? {
        onStart: (visitId) => {
          setDropped(null)
          setDragging(visitId)
        },
        hint: (target) => dropHint(target, placements.data, currency),
        onEnd: (visitId, target) => {
          setDragging(null)
          if (target && !target.current) {
            setDropped({ visitId, target })
          }
        },
      }
    : undefined
  // The same on the schedule: a row is a vehicle and the time picks the place among its stops
  const ganttDrag: GanttDrag | undefined = adjustable
    ? {
        onStart: (visitId) => {
          setDropped(null)
          setDragging(visitId)
        },
        hint: (visitId, drop) =>
          dropHint(drop ? ganttTarget(drop.view, detail.data, visitId, drop.seconds) : null, placements.data, currency),
        onEnd: (visitId, drop) => {
          setDragging(null)
          const target = drop ? ganttTarget(drop.view, detail.data, visitId, drop.seconds) : null
          if (target && !target.current) {
            setDropped({ visitId, target, onSchedule: true })
          }
        },
      }
    : undefined
  const violationCount = explanation.data?.violations.length ?? 0

  return (
    <section className="page planner">
      <header className="page-header">
        <div>
          <p className="breadcrumbs">
            <Link to={`/planes?fecha=${summary.serviceDate}`}>{tr('Planificación', 'Planning')}</Link>
            <ChevronRight />
            <CalendarClock />
            <span className="capitalize">{longDate(summary.serviceDate)}</span>
          </p>
          <h1>
            {summary.name}{' '}
            <Badge tone={SCENARIO_TONE[status]} live={status === 'SOLVING'}>
              {SCENARIO_STATUS[status]}
            </Badge>
          </h1>
          <p className="page-description row" style={{ flexWrap: 'wrap', gap: '0.35rem 1rem', marginTop: '0.45rem' }}>
            <span className="row" style={{ gap: 6 }}>
              <Gauge size={14} /> {WEIGHT_PROFILES[summary.weightProfile].label}
            </span>
            <span className="row" style={{ gap: 6 }}>
              <Package size={14} />{' '}
              {tr(`${summary.orders} pedidos en ${summary.stops} paradas`, `${summary.orders} orders in ${summary.stops} stops`)}
            </span>
            <span className="row" style={{ gap: 6 }}>
              <Truck size={14} /> {tr(`${summary.vehicles} vehículos`, `${summary.vehicles} vehicles`)}
            </span>
            <span className="row" style={{ gap: 6 }}>
              <Timer size={14} />{' '}
              {tr(`hasta ${summary.timeLimitSeconds} s para optimizar`, `up to ${summary.timeLimitSeconds} s to optimize`)}
            </span>
          </p>
        </div>
        <div className="actions">
          {editable && status === 'DRAFT' && (
            <>
              <button
                type="button"
                className="ghost"
                disabled={action.isPending}
                onClick={() => setConfirm('archive')}
                title={tr('Archivar', 'Archive')}
              >
                <Archive />
                {tr('Archivar', 'Archive')}
              </button>
              <button
                type="button"
                className={hasSolution ? 'secondary' : undefined}
                disabled={action.isPending || summary.stops === 0 || summary.vehicles === 0}
                onClick={() => action.mutate('solve')}
              >
                {action.isPending && action.variables === 'solve' ? <ButtonSpinner /> : <Workflow />}
                {hasSolution ? tr('Optimizar de nuevo', 'Optimize again') : tr('Optimizar', 'Optimize')}
              </button>
              {hasSolution && (
                <button type="button" disabled={action.isPending} onClick={() => setConfirm('publish')}>
                  <Send />
                  {tr('Publicar', 'Publish')}
                </button>
              )}
            </>
          )}
          {editable && status === 'SOLVING' && (
            <button type="button" className="secondary" disabled={action.isPending} onClick={() => action.mutate('stop')}>
              <Square />
              {tr('Detener y quedarme con el mejor', 'Stop and keep the best')}
            </button>
          )}
          {editable && status === 'PUBLISHED' && ownChanges.data?.routesStarted === false && (
            <button type="button" className="secondary" disabled={action.isPending} onClick={() => setConfirm('unpublish')}>
              <Undo2 />
              {tr('Retirar publicación', 'Withdraw publication')}
            </button>
          )}
          {hasSolution && !solving && (
            <DownloadButton
              path={plans.allRoutesPath(id)}
              name={tr('rutas.pdf', 'routes.pdf')}
              label={tr('Hojas de ruta (PDF)', 'Route sheets (PDF)')}
            />
          )}
        </div>
      </header>

      <ErrorMessage error={action.error} />
      <ErrorMessage error={refresh.error} />
      <ErrorMessage error={adjust.error} />
      {status === 'REPLACED' && (
        <div className="alert alert-info" role="status">
          {tr(
            'Un plan más reciente reemplazó las rutas de este que seguían en el patio. Las que ya habían salido siguen bajo este plan hasta terminar; síguelas en Rutas.',
            'A newer plan replaced this one’s routes that were still in the yard. The ones already out stay under this plan until they finish; follow them in Routes.',
          )}
        </div>
      )}
      {!solving && (
        <ChangesBanner
          id={id}
          status={status}
          serviceDate={summary.serviceDate}
          editable={editable}
          pending={refresh.isPending}
          onRefresh={() => refresh.mutate()}
        />
      )}
      {live?.error && (
        <div className="alert alert-error">
          {tr('La optimización falló:', 'The optimization failed:')} {live.error}
        </div>
      )}
      {solving && <SolvingBanner timeLimitSeconds={summary.timeLimitSeconds} score={live?.score ?? summary.score} />}
      {summary.vehicles === 0 && (
        <div className="alert alert-warning">
          {tr(
            'El escenario no tiene vehículos: guarda en Flota qué vehículos salen ese día y crea otro escenario.',
            'The scenario has no vehicles: save in Fleet which vehicles go out that day and create another scenario.',
          )}
        </div>
      )}

      <KpiStrip
        kpis={kpis}
        feasible={feasible}
        hasSolution={hasSolution || Boolean(live?.kpis)}
        currency={currency}
        onShow={(next) => {
          setPanel(next)
          // Below the map on a narrow screen: bring the list into view
          document.querySelector('.planner-side')?.scrollIntoView({ behavior: 'smooth', block: 'nearest' })
        }}
      />

      <div className="planner-body">
        <div className="planner-map">
          <RouteMap
            detail={detail.data}
            routes={routes}
            geometry={geometry.data}
            selected={selected}
            onSelect={setSelected}
            drag={stopDrag}
          />
          {adjustable && dropped && !dropped.onSchedule && (
            <DropCard
              key={`${dropped.visitId}:${dropped.target.vehicleId}:${dropped.target.position}`}
              scenarioId={id}
              target={dropped.target}
              placements={placements.data}
              error={placements.error}
              currency={currency}
              onMoreOptions={() => {
                setMoving({
                  visitId: dropped.visitId,
                  initial: { vehicleId: dropped.target.vehicleId, position: dropped.target.position },
                })
                setDropped(null)
              }}
              onClose={() => setDropped(null)}
            />
          )}
        </div>
        <aside className="planner-side">
          <div className="tabs pills" role="tablist">
            <button type="button" role="tab" aria-selected={panel === 'routes'} onClick={() => setPanel('routes')}>
              <Route />
              {tr('Rutas', 'Routes')} <Badge>{routes.length}</Badge>
            </button>
            <button type="button" role="tab" aria-selected={panel === 'unassigned'} onClick={() => setPanel('unassigned')}>
              <MapPinOff />
              {tr('Fuera', 'Left out')} {unassignedCount > 0 && <Badge tone="warning">{unassignedCount}</Badge>}
            </button>
            <button type="button" role="tab" aria-selected={panel === 'violations'} onClick={() => setPanel('violations')}>
              <ShieldAlert />
              {tr('Reglas', 'Rules')} {violationCount > 0 && <Badge tone="danger">{violationCount}</Badge>}
            </button>
          </div>
          <div className="side-scroll">
            {panel === 'routes' &&
              (routes.length === 0 ? (
                solving ? (
                  <Spinner label={tr('Buscando el primer plan…', 'Looking for the first plan…')} />
                ) : (
                  <Empty icon={Workflow}>{tr('Optimiza el escenario para ver las rutas.', 'Optimize the scenario to see the routes.')}</Empty>
                )
              ) : (
                <RouteList
                  scenarioId={id}
                  routes={routes}
                  dimensions={problem.dimensions}
                  currency={currency}
                  selected={selected}
                  onSelect={setSelected}
                  downloadable={!solving}
                  adjustable={adjustable}
                  adjusting={adjust.isPending}
                  onMove={(visitId) => setMoving({ visitId })}
                  onPin={(visitId, pinned) => adjust.mutate({ visitId, pinned })}
                  onLock={(vehicleId, locked) => adjust.mutate({ vehicleId, locked })}
                />
              ))}
            {panel === 'unassigned' && (
              <>
                <ErrorMessage error={explanation.error} />
                {!hasSolution && problem.skipped.length === 0 ? (
                  <Empty icon={Workflow}>
                    {tr('Optimiza el escenario para saber qué queda fuera.', 'Optimize the scenario to find out what is left out.')}
                  </Empty>
                ) : explanation.data && explanation.data.unassigned.length === 0 ? (
                  <Empty icon={CircleCheck}>{tr('Todos los pedidos entraron en el plan.', 'Every order made it into the plan.')}</Empty>
                ) : (
                  <ul className="issue-list">
                    {(explanation.data?.unassigned ?? problem.skipped.map((skipped) => ({
                      orderId: skipped.orderId,
                      orderRef: skipped.orderRef,
                      customerName: skipped.customerName,
                      visitId: null,
                      reason: skipped.reason as keyof typeof UNASSIGNED_REASONS,
                      missingSkills: [],
                    }))).map((item) => (
                      <li key={item.orderId}>
                        <strong>
                          {item.orderRef} · {item.customerName}
                        </strong>
                        <span>
                          {UNASSIGNED_REASONS[item.reason] ?? item.reason}
                          {item.missingSkills.length > 0 &&
                            tr(
                              ` Falta: ${item.missingSkills.map((skill) => SKILLS[skill]).join(', ')}.`,
                              ` Missing: ${item.missingSkills.map((skill) => SKILLS[skill]).join(', ')}.`,
                            )}
                        </span>
                        {adjustable && item.visitId && (
                          <button type="button" className="link" onClick={() => item.visitId && setMoving({ visitId: item.visitId })}>
                            <ArrowRightLeft size={14} /> {tr('Acomodar en un camión', 'Fit into a truck')}
                          </button>
                        )}
                      </li>
                    ))}
                  </ul>
                )}
              </>
            )}
            {panel === 'violations' &&
              (!hasSolution ? (
                <Empty icon={Workflow}>{tr('Optimiza el escenario para revisar las reglas.', 'Optimize the scenario to check the rules.')}</Empty>
              ) : explanation.data && explanation.data.violations.length === 0 ? (
                <Empty icon={ShieldCheck}>{tr('El plan cumple todas las reglas duras.', 'The plan meets every hard rule.')}</Empty>
              ) : (
                <ul className="issue-list danger">
                  {(explanation.data?.violations ?? []).map((violation, index) => (
                    <li key={index}>
                      <strong>{VIOLATIONS[violation.kind]}</strong>
                      <span>
                        {violation.vehicleId && vehicleName(violation.vehicleId)}
                        {violation.visitId && ` · ${visitName(violation.visitId)}`}
                        {violation.kind === 'LATE_ARRIVAL' || violation.kind === 'PAST_SHIFT_END' || violation.kind === 'WORKDAY_TOO_LONG'
                          ? ` · ${violation.amount} min`
                          : ''}
                      </span>
                    </li>
                  ))}
                </ul>
              ))}
          </div>
        </aside>
      </div>

      {routes.length > 0 && (
        <section className="card flush">
          <header className="card-header">
            <div>
              <h2>
                <Clock />
                {tr('Horario de las rutas', 'Route schedule')}
              </h2>
              <p>{tr('Turno, esperas y servicio de cada parada a lo largo del día.', 'Shift, waits and service of each stop through the day.')}</p>
            </div>
          </header>
          <div className="card-body gantt-body">
            <Gantt routes={routes} selected={selected} onSelect={setSelected} drag={ganttDrag} />
            {adjustable && dropped?.onSchedule && (
              <DropCard
                key={`${dropped.visitId}:${dropped.target.vehicleId}:${dropped.target.position}`}
                scenarioId={id}
                target={dropped.target}
                placements={placements.data}
                error={placements.error}
                currency={currency}
                onMoreOptions={() => {
                  setMoving({
                    visitId: dropped.visitId,
                    initial: { vehicleId: dropped.target.vehicleId, position: dropped.target.position },
                  })
                  setDropped(null)
                }}
                onClose={() => setDropped(null)}
              />
            )}
          </div>
        </section>
      )}

      {moving && (
        <MoveStopDialog
          scenarioId={id}
          visitId={moving.visitId}
          initial={moving.initial}
          currency={currency}
          onClose={() => setMoving(null)}
        />
      )}

      {confirm && (
        <ConfirmDialog
          kind={confirm}
          feasible={feasible}
          replaces={confirm === 'publish' ? replaces : []}
          replacesInPart={replacesChanges.data?.routesStarted ?? false}
          blockedBy={confirm === 'publish' ? blockedBy : undefined}
          pending={action.isPending}
          error={action.error}
          onCancel={() => {
            setConfirm(null)
            action.reset()
          }}
          onConfirm={() => action.mutate(confirm)}
        />
      )}
    </section>
  )
}
