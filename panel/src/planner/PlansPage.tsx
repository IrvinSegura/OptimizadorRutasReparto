import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery } from '@tanstack/react-query'
import { CalendarClock, GitCompareArrows, Plus, Route, Workflow } from 'lucide-react'
import { useMemo, useState } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { useNavigate, useSearchParams } from 'react-router'
import { z } from 'zod'
import { plans } from '../api/endpoints'
import { useOrganization, useSession } from '../api/session'
import type { ScenarioStatus, ScenarioSummary } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { DateInput } from '../components/pickers'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, DateNav, ErrorMessage, Field, Modal, PageHeader, type Tone } from '../components/ui'
import { addDays, dateTime, distance, longDate, money, today } from '../lib/format'
import { canPlan, SCENARIO_STATUS, WEIGHT_PROFILES } from '../lib/labels'
import { useDepots } from '../fleet/use-fleet'
import { ScenarioComparison } from './ScenarioComparison'
import { tr } from '../lib/i18n'

export const SCENARIO_TONE: Record<ScenarioStatus, Tone> = {
  DRAFT: 'neutral',
  SOLVING: 'info',
  PUBLISHED: 'success',
  REPLACED: 'info',
  ARCHIVED: 'neutral',
}

const helper = columnHelper<ScenarioSummary>()

export function PlansPage() {
  const session = useSession()
  const organization = useOrganization()
  const navigate = useNavigate()
  const [params, setParams] = useSearchParams()
  const date = params.get('fecha') ?? addDays(today(), 1)
  const [creating, setCreating] = useState(false)
  // The scenarios ticked to compare, in the order they were ticked: the first is the base
  const [chosen, setChosen] = useState<string[]>([])
  const [comparing, setComparing] = useState(false)
  const scenarios = useQuery({ queryKey: ['plans', date], queryFn: () => plans.list(date) })
  const currency = organization?.currency ?? 'MXN'
  const toCompare = chosen
    .map((id) => scenarios.data?.find((scenario) => scenario.id === id))
    .filter((scenario): scenario is ScenarioSummary => scenario !== undefined)
  const toggle = (id: string) =>
    setChosen((current) => (current.includes(id) ? current.filter((item) => item !== id) : [...current, id].slice(-4)))
  const remove = (id: string) => {
    const next = chosen.filter((item) => item !== id)
    setChosen(next)
    if (next.length < 2) {
      setComparing(false)
    }
  }

  const columns = useMemo(
    () =>
      helper.columns([
        helper.display({
          id: 'compare',
          header: () => <span className="sr-only">{tr('Comparar', 'Compare')}</span>,
          meta: { className: 'cell-check' },
          cell: ({ row }) => (
            <label
              className="compare-check"
              title={tr('Elegir para comparar', 'Choose to compare')}
              onClick={(event) => event.stopPropagation()}
              onKeyDown={(event) => event.stopPropagation()}
            >
              <input
                type="checkbox"
                aria-label={tr(`Comparar ${row.original.name}`, `Compare ${row.original.name}`)}
                checked={chosen.includes(row.original.id)}
                onChange={() => toggle(row.original.id)}
              />
            </label>
          ),
        }),
        helper.accessor('name', {
          header: tr('Escenario', 'Scenario'),
          cell: (info) => (
            <>
              <strong>{info.getValue()}</strong>
              <span className="cell-sub">{WEIGHT_PROFILES[info.row.original.weightProfile].label}</span>
            </>
          ),
        }),
        helper.accessor('status', {
          header: tr('Estado', 'Status'),
          cell: (info) => <Badge tone={SCENARIO_TONE[info.getValue()]}>{SCENARIO_STATUS[info.getValue()]}</Badge>,
        }),
        helper.display({
          id: 'orders',
          header: tr('Pedidos', 'Orders'),
          meta: { align: 'end' },
          cell: ({ row }) => {
            const kpis = row.original.kpis
            return kpis
              ? tr(`${kpis.assignedOrders} de ${row.original.orders}`, `${kpis.assignedOrders} of ${row.original.orders}`)
              : row.original.orders
          },
        }),
        helper.display({
          id: 'vehicles',
          header: tr('Vehículos', 'Vehicles'),
          meta: { align: 'end' },
          cell: ({ row }) =>
            row.original.kpis
              ? tr(
                  `${row.original.kpis.vehiclesUsed} de ${row.original.vehicles}`,
                  `${row.original.kpis.vehiclesUsed} of ${row.original.vehicles}`,
                )
              : row.original.vehicles,
        }),
        helper.display({
          id: 'distance',
          header: tr('Distancia', 'Distance'),
          meta: { align: 'end' },
          cell: ({ row }) => (row.original.kpis ? distance(row.original.kpis.distanceMeters) : '—'),
        }),
        helper.display({
          id: 'cost',
          header: tr('Costo', 'Cost'),
          meta: { align: 'end' },
          cell: ({ row }) => (row.original.kpis ? money(row.original.kpis.costCents, currency) : '—'),
        }),
        helper.display({
          id: 'feasible',
          header: tr('Reglas', 'Rules'),
          cell: ({ row }) =>
            row.original.score === null ? (
              '—'
            ) : row.original.feasible ? (
              <Badge tone="success">{tr('Cumple', 'Complies')}</Badge>
            ) : (
              <Badge tone="danger">{tr('Rompe reglas', 'Breaks rules')}</Badge>
            ),
        }),
        helper.accessor('createdAt', {
          header: tr('Creado', 'Created'),
          cell: (info) => <span className="muted nowrap">{dateTime(info.getValue())}</span>,
        }),
      ]),
    // The checkbox column reads which scenarios are ticked
    [currency, chosen],
  )

  const editable = canPlan(session.role)
  const newButton = editable && (
    <button type="button" onClick={() => setCreating(true)}>
      <Plus />
      {tr('Nuevo escenario', 'New scenario')}
    </button>
  )

  return (
    <section className="page">
      <PageHeader
        eyebrow={
          <>
            <CalendarClock />
            <span className="capitalize">{longDate(date)}</span>
          </>
        }
        title={tr('Planificación', 'Planning')}
        description={tr(
          'Cada escenario es una foto de los pedidos y vehículos del día. Optimízalo, revisa el resultado y publícalo.',
          'Each scenario is a snapshot of the day’s orders and vehicles. Optimize it, review the result and publish it.',
        )}
        actions={
          <>
            <DateNav
              value={date}
              onChange={(next) => {
                setChosen([])
                setComparing(false)
                setParams({ fecha: next }, { replace: true })
              }}
              label={tr('Día de servicio', 'Service day')}
            />
            {newButton}
          </>
        }
      />
      <ErrorMessage error={scenarios.error} />
      <DataTable
        columns={columns}
        data={scenarios.data ?? []}
        loading={scenarios.isPending}
        rowKey={(scenario) => scenario.id}
        onRowClick={(scenario) => void navigate(`/planes/${scenario.id}`)}
        emptyIcon={Route}
        emptyTitle={tr('Sin escenarios para este día', 'No scenarios for this day')}
        empty={tr(
          'Crea uno con los pedidos pendientes y los vehículos que salen; luego optimízalo y publícalo.',
          'Create one with the pending orders and the vehicles going out; then optimize it and publish it.',
        )}
        emptyAction={
          editable && (
            <button type="button" onClick={() => setCreating(true)}>
              <Workflow />
              {tr('Crear el primer escenario', 'Create the first scenario')}
            </button>
          )
        }
      />
      {toCompare.length > 0 && !comparing && (
        <div className="compare-bar" role="status">
          <span>
            {toCompare.length === 1
              ? tr('Elige otro escenario para compararlos.', 'Choose another scenario to compare them.')
              : tr(
                  `${toCompare.length} escenarios elegidos${toCompare.length === 4 ? ' (máximo)' : ''}.`,
                  `${toCompare.length} scenarios chosen${toCompare.length === 4 ? ' (maximum)' : ''}.`,
                )}
          </span>
          <div className="row">
            <button type="button" className="secondary sm" onClick={() => setChosen([])}>
              {tr('Quitar selección', 'Clear selection')}
            </button>
            <button type="button" className="sm" disabled={toCompare.length < 2} onClick={() => setComparing(true)}>
              <GitCompareArrows />
              {tr('Comparar', 'Compare')}
            </button>
          </div>
        </div>
      )}
      {comparing && toCompare.length >= 2 && (
        <ScenarioComparison
          scenarios={toCompare}
          currency={currency}
          onRemove={remove}
          onClose={() => setComparing(false)}
        />
      )}
      {creating && (
        <NewScenarioDialog
          date={date}
          onClose={() => setCreating(false)}
          onCreated={(id) => void navigate(`/planes/${id}`)}
        />
      )}
    </section>
  )
}

const scenarioSchema = z.object({
  serviceDate: z.iso.date(tr('Elige el día.', 'Choose the day.')),
  name: z.string().trim().max(80),
  depotId: z.string(),
  weightProfile: z.enum(['BALANCED', 'FEWER_VEHICLES', 'FEWER_KILOMETERS', 'STRICT_PUNCTUALITY', 'EVEN_WORKDAYS', 'LOWER_EMISSIONS']),
  timeLimitSeconds: z
    .number({ error: tr('Escribe los segundos.', 'Enter the seconds.') })
    .int()
    .min(5, tr('Al menos 5 segundos.', 'At least 5 seconds.'))
    .max(600, tr('Máximo 600 segundos.', 'At most 600 seconds.')),
})

type ScenarioForm = z.infer<typeof scenarioSchema>

function NewScenarioDialog({
  date,
  onClose,
  onCreated,
}: {
  date: string
  onClose: () => void
  onCreated: (id: string) => void
}) {
  const depots = useDepots()
  const toast = useToast()
  const form = useForm<ScenarioForm>({
    resolver: zodResolver(scenarioSchema),
    defaultValues: { serviceDate: date, name: '', depotId: '', weightProfile: 'BALANCED', timeLimitSeconds: 60 },
  })
  const create = useMutation({
    mutationFn: (values: ScenarioForm) =>
      plans.create({
        serviceDate: values.serviceDate,
        name: values.name || null,
        depotId: values.depotId || null,
        weightProfile: values.weightProfile,
        timeLimitSeconds: values.timeLimitSeconds,
      }),
    onSuccess: (detail) => {
      toast.success(
        tr('Escenario creado', 'Scenario created'),
        tr(
          `${detail.summary.orders} pedidos y ${detail.summary.vehicles} vehículos.`,
          `${detail.summary.orders} orders and ${detail.summary.vehicles} vehicles.`,
        ),
      )
      onCreated(detail.summary.id)
    },
  })
  const errors = form.formState.errors
  const profile = form.watch('weightProfile')
  return (
    <Modal
      title={tr('Nuevo escenario', 'New scenario')}
      description={tr(
        'Una foto de los pedidos pendientes y los vehículos que salen ese día.',
        'A snapshot of the pending orders and the vehicles going out that day.',
      )}
      icon={Workflow}
      onClose={onClose}
    >
      <form className="form-grid" onSubmit={form.handleSubmit((values) => create.mutate(values))} noValidate>
        <p className="span-all help">
          {tr(
            'Lo que cambie después en pedidos o flota no afecta al escenario; para tomarlo en cuenta crea otro.',
            'Later changes to orders or the fleet do not affect the scenario; to take them into account, create another one.',
          )}
        </p>
        <Field label={tr('Día de servicio', 'Service day')} error={errors.serviceDate?.message}>
          <Controller
            control={form.control}
            name="serviceDate"
            render={({ field }) => <DateInput {...field} invalid={Boolean(errors.serviceDate)} />}
          />
        </Field>
        <Field label={tr('Nombre', 'Name')} error={errors.name?.message} hint={tr('Opcional.', 'Optional.')}>
          <input {...form.register('name')} />
        </Field>
        <Field label={tr('Almacén', 'Depot')}>
          <select {...form.register('depotId')}>
            <option value="">{tr('Todos', 'All')}</option>
            {(depots.data ?? []).map((depot) => (
              <option key={depot.id} value={depot.id}>
                {depot.name}
              </option>
            ))}
          </select>
        </Field>
        <Field
          label={tr('Tiempo para optimizar (s)', 'Time to optimize (s)')}
          error={errors.timeLimitSeconds?.message}
          hint={tr('De 5 a 600.', 'From 5 to 600.')}
        >
          <input type="number" min={5} max={600} {...form.register('timeLimitSeconds', { valueAsNumber: true })} />
        </Field>
        <Field label={tr('Objetivo', 'Goal')} hint={WEIGHT_PROFILES[profile].hint}>
          <select {...form.register('weightProfile')}>
            {Object.entries(WEIGHT_PROFILES).map(([value, { label }]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        <div className="span-all">
          <ErrorMessage error={create.error} />
        </div>
        <div className="actions span-all">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={create.isPending}>
            {create.isPending ? <ButtonSpinner /> : <Workflow />}
            {tr('Crear escenario', 'Create scenario')}
          </button>
        </div>
      </form>
    </Modal>
  )
}
