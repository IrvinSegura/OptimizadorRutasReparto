import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CalendarRange, Check, Sparkles, Store } from 'lucide-react'
import { useState } from 'react'
import { sales } from '../api/endpoints'
import { useSession } from '../api/session'
import type { RepLoad, TerritoryAssignment, TerritoryView } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, ErrorMessage, Field, type Tone } from '../components/ui'
import { integer } from '../lib/format'
import { canPlan } from '../lib/labels'
import { tr } from '../lib/i18n'
import { slotsLabel } from './salesLabels'

const STATUS: Record<TerritoryView['plan']['status'], { label: string; tone: Tone }> = {
  SOLVING: { label: tr('Optimizando…', 'Optimizing…'), tone: 'info' },
  SOLVED: { label: tr('Listo para revisar', 'Ready to review'), tone: 'success' },
  APPLIED: { label: tr('Aplicado', 'Applied'), tone: 'neutral' },
  FAILED: { label: tr('Falló', 'Failed'), tone: 'danger' },
}

const loadHelper = columnHelper<RepLoad>()
const LOAD_COLUMNS = loadHelper.columns([
  loadHelper.accessor('repName', { header: tr('Vendedor', 'Sales rep'), cell: (info) => <strong>{info.getValue() ?? '—'}</strong> }),
  loadHelper.accessor('stores', { header: tr('Tiendas', 'Stores'), cell: (info) => integer(info.getValue()), meta: { align: 'end' } }),
  loadHelper.accessor('averageMinutes', {
    header: tr('Día promedio', 'Average day'),
    cell: (info) => `${info.getValue()} min`,
    meta: { align: 'end' },
  }),
  loadHelper.display({
    id: 'range',
    header: tr('Del más corto al más largo', 'Shortest to longest'),
    cell: (info) => `${info.row.original.quietestMinutes}–${info.row.original.busiestMinutes} min`,
    meta: { align: 'end' },
  }),
  loadHelper.accessor('workingDays', {
    header: tr('Días con visitas (de 4 semanas)', 'Days with visits (of 4 weeks)'),
    cell: (info) => integer(info.getValue()),
    meta: { align: 'end' },
  }),
])

const assignmentHelper = columnHelper<TerritoryAssignment>()
const ASSIGNMENT_COLUMNS = assignmentHelper.columns([
  assignmentHelper.accessor('customerName', {
    header: tr('Tienda', 'Store'),
    cell: (info) => (
      <div className="results-customer">
        <strong>{info.getValue() ?? '—'}</strong>
        <span className="mono muted">{info.row.original.label}</span>
      </div>
    ),
  }),
  assignmentHelper.accessor('repName', {
    header: tr('Vendedor', 'Sales rep'),
    cell: (info) => (
      <span className="sales-change">
        {info.getValue() ?? '—'}
        {info.row.original.repChanged && <Badge tone="warning">{tr('Cambia', 'Changes')}</Badge>}
      </span>
    ),
  }),
  assignmentHelper.accessor('slots', {
    header: tr('Días', 'Days'),
    cell: (info) => (
      <span className="sales-change">
        {slotsLabel(info.getValue(), info.row.original.frequency)}
        {info.row.original.daysChanged && <Badge tone="warning">{tr('Cambia', 'Changes')}</Badge>}
      </span>
    ),
  }),
])

export function Territory() {
  const session = useSession()
  const planner = canPlan(session.role)
  const toast = useToast()
  const queryClient = useQueryClient()
  const [maxVisits, setMaxVisits] = useState(25)
  const [seconds, setSeconds] = useState(30)
  const recent = useQuery({ queryKey: ['sales', 'territories'], queryFn: sales.territories })
  const latestId = recent.data?.[0]?.id
  const latest = useQuery({
    queryKey: ['sales', 'territory', latestId],
    queryFn: () => sales.territory(latestId!),
    enabled: Boolean(latestId),
    // While it solves, ask again every two seconds
    refetchInterval: (query) => (query.state.data?.plan.status === 'SOLVING' ? 2000 : false),
  })
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['sales'] })
  const solve = useMutation({
    mutationFn: () => sales.solveTerritory(maxVisits, seconds),
    onSuccess: refresh,
  })
  const apply = useMutation({
    mutationFn: (id: string) => sales.applyTerritory(id),
    onSuccess: (result) => {
      refresh()
      toast.success(
        tr(`${integer(result.placed)} tiendas con vendedor y días`, `${integer(result.placed)} stores with a rep and days`),
        tr('Las rutas del día se arman con ellos.', 'The day’s routes are built from them.'),
      )
    },
  })
  const view = latest.data
  const solving = view?.plan.status === 'SOLVING'
  const feasible = view?.plan.hardScore === 0
  return (
    <>
      {planner && (
        <form
          className="card sales-solve"
          onSubmit={(event) => {
            event.preventDefault()
            solve.mutate()
          }}
        >
          <p className="muted">
            {tr(
              'Reparte las tiendas entre los vendedores y les da días en un ciclo de cuatro semanas: zonas compactas, jornadas parejas, las visitas de una misma tienda separadas y los menos cambios posibles frente a lo que ya tienen.',
              'Splits the stores among the sales reps and gives them days in a four-week cycle: compact areas, even workdays, visits to the same store spread apart and as few changes as possible from what they have now.',
            )}
          </p>
          <div className="sales-solve-fields">
            <Field label={tr('Máximo de tiendas por día', 'Most stores per day')}>
              <input
                type="number"
                min={1}
                max={200}
                value={maxVisits}
                onChange={(event) => setMaxVisits(Math.min(200, Math.max(1, Number(event.target.value) || 1)))}
              />
            </Field>
            <Field label={tr('Tiempo para optimizar (s)', 'Time to optimize (s)')}>
              <input
                type="number"
                min={5}
                max={600}
                value={seconds}
                onChange={(event) => setSeconds(Math.min(600, Math.max(5, Number(event.target.value) || 5)))}
              />
            </Field>
            <button type="submit" disabled={solve.isPending || solving}>
              {solve.isPending || solving ? <ButtonSpinner /> : <Sparkles />}
              {tr('Optimizar territorio', 'Optimize territory')}
            </button>
          </div>
          <ErrorMessage error={solve.error ?? apply.error} />
        </form>
      )}
      <ErrorMessage error={recent.error ?? latest.error} />
      {!latestId && !recent.isPending && (
        <p className="muted sales-empty">{tr('Aún no se ha optimizado ningún territorio.', 'No territory has been optimized yet.')}</p>
      )}
      {view && (
        <>
          <div className="sales-summary">
            <Badge tone={STATUS[view.plan.status].tone} live={solving}>
              {STATUS[view.plan.status].label}
            </Badge>
            {!solving && view.plan.status !== 'FAILED' && (
              <>
                <span>{tr(`${integer(view.stores)} tiendas`, `${integer(view.stores)} stores`)}</span>
                <span>{tr(`${integer(view.moved)} cambian de vendedor o días`, `${integer(view.moved)} change rep or days`)}</span>
                {!feasible && (
                  <Badge
                    tone="danger"
                    title={tr(
                      'Algún día queda con más tiendas del máximo, o en un día que el vendedor no trabaja',
                      'Some day ends up with more stores than the maximum, or on a day the rep does not work',
                    )}
                  >
                    {tr('No caben todas las reglas', 'Not every rule fits')}
                  </Badge>
                )}
              </>
            )}
            {view.plan.error && <span className="field-error">{view.plan.error}</span>}
            {planner && view.plan.status === 'SOLVED' && (
              <button type="button" onClick={() => apply.mutate(view.plan.id)} disabled={apply.isPending}>
                {apply.isPending ? <ButtonSpinner /> : <Check />}
                {tr('Aplicar territorio', 'Apply territory')}
              </button>
            )}
          </div>
          {!solving && view.reps.length > 0 && (
            <section className="results-section">
              <div className="results-section-head">
                <h2>
                  <CalendarRange /> {tr('Carga por vendedor', 'Load per sales rep')}
                </h2>
                <p className="muted">{tr('Minutos de visita por día, sin contar los traslados.', 'Visit minutes per day, not counting travel.')}</p>
              </div>
              <DataTable columns={LOAD_COLUMNS} data={view.reps} rowKey={(row) => row.repId} />
            </section>
          )}
          {!solving && view.assignments.length > 0 && (
            <section className="results-section">
              <div className="results-section-head">
                <h2>
                  <Store /> {tr('Tiendas', 'Stores')}
                </h2>
              </div>
              <DataTable columns={ASSIGNMENT_COLUMNS} data={view.assignments} rowKey={(row) => row.locationId} />
            </section>
          )}
        </>
      )}
    </>
  )
}
