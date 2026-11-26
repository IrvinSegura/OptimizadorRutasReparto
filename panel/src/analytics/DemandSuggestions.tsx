import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, PackageSearch, X } from 'lucide-react'
import { useMemo, useState } from 'react'
import { analytics, orders } from '../api/endpoints'
import { useSession } from '../api/session'
import type { CapacityDimension, DemandAccuracy, DemandSuggestion } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage } from '../components/ui'
import { addDays, integer, quantities, today } from '../lib/format'
import { canPlan } from '../lib/labels'
import { dayLabel } from './charts'
import { language, tr } from '../lib/i18n'

const helper = columnHelper<DemandSuggestion>()

const CONFIDENCE: Record<DemandSuggestion['confidence'], string> = {
  HIGH: tr('Alta', 'High'),
  MEDIUM: tr('Media', 'Medium'),
  LOW: tr('Baja', 'Low'),
}

/** "Pide casi todos los lunes", "Pide cada ~9 días"… in words a planner reads at a glance. */
export function why(suggestion: DemandSuggestion): string {
  if (suggestion.method === 'INTERMITTENT') {
    return tr(
      `Pide cada ~${Math.round(suggestion.intervalDays)} días; el último hace ${suggestion.daysSinceLast}`,
      `Orders every ~${Math.round(suggestion.intervalDays)} days; the last one ${suggestion.daysSinceLast} ago`,
    )
  }
  if (language === 'en') {
    const every = suggestion.cadenceWeeks === 2 ? 'every two weeks' : 'every week'
    return `Ordered ${suggestion.weeksOrdered} of ${suggestion.weeksSeen} times on this day (${every})`
  }
  const every = suggestion.cadenceWeeks === 2 ? 'cada dos semanas' : 'cada semana'
  return `Pidió ${suggestion.weeksOrdered} de ${suggestion.weeksSeen} veces este día (${every})`
}

/** "86 %", or "—" without data. */
export function share(value: number | null): string {
  return value == null ? '—' : `${Math.round(value * 100)} %`
}

/** A reference for the order made from a suggestion, so applying it twice changes nothing. */
export function suggestedRef(suggestion: Pick<DemandSuggestion, 'locationId' | 'date'>): string {
  return `PR-${suggestion.date.replaceAll('-', '')}-${suggestion.locationId.slice(0, 8)}`
}

/**
 * Places expected to order on a day that have not ordered yet, from their habit on that weekday or how often they
 * order. Applying one creates the order with the expected quantities; dismissing hides it for that day.
 */
export function DemandSuggestions() {
  const session = useSession()
  const allowed = canPlan(session.role)
  const toast = useToast()
  const queryClient = useQueryClient()
  const [date, setDate] = useState(() => addDays(today(), 1))
  const forecast = useQuery({
    queryKey: ['analytics', 'demand', date],
    queryFn: () => analytics.demandSuggestions(date),
    enabled: allowed,
  })
  const dimensions = (forecast.data?.dimensions ?? []) as CapacityDimension[]
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['analytics', 'demand'] })
  const apply = useMutation({
    mutationFn: (suggestion: DemandSuggestion) =>
      orders.create({
        externalRef: suggestedRef(suggestion),
        customerId: suggestion.customerId,
        locationId: suggestion.locationId,
        serviceDate: suggestion.date,
        kind: 'DELIVERY',
        priority: 'NORMAL',
        demand: suggestion.quantities,
        notes: tr('Pedido sugerido por el pronóstico', 'Order suggested by the forecast'),
      }),
    onSuccess: (_, suggestion) => {
      refresh()
      void queryClient.invalidateQueries({ queryKey: ['orders'] })
      toast.success(
        tr(`${suggestion.customerName}: pedido creado`, `${suggestion.customerName}: order created`),
        tr(`Para el ${dayLabel(suggestion.date)}.`, `For ${dayLabel(suggestion.date)}.`),
      )
    },
  })
  const dismiss = useMutation({
    mutationFn: (suggestion: DemandSuggestion) => analytics.dismissDemand(suggestion.locationId, suggestion.date),
    onSuccess: refresh,
  })
  const busy = (suggestion: DemandSuggestion) =>
    (apply.isPending && apply.variables?.locationId === suggestion.locationId) ||
    (dismiss.isPending && dismiss.variables?.locationId === suggestion.locationId)

  const columns = useMemo(
    () =>
      helper.columns([
        helper.accessor('customerName', {
          header: tr('Cliente', 'Customer'),
          cell: (info) => (
            <div className="results-customer">
              <strong>{info.getValue()}</strong>
              <span className="mono muted">
                {[info.row.original.customerCode, info.row.original.label].filter(Boolean).join(' · ')}
              </span>
            </div>
          ),
        }),
        helper.accessor('quantities', {
          header: tr('Pedido esperado', 'Expected order'),
          cell: (info) => quantities(info.getValue(), dimensions),
          meta: { align: 'end' },
        }),
        helper.display({
          id: 'why',
          header: tr('Por qué', 'Why'),
          cell: (info) => <span className="muted">{why(info.row.original)}</span>,
        }),
        helper.accessor('confidence', {
          header: tr('Confianza', 'Confidence'),
          cell: (info) => (
            <span className={`demand-confidence ${info.getValue().toLowerCase()}`}>{CONFIDENCE[info.getValue()]}</span>
          ),
        }),
        helper.display({
          id: 'actions',
          header: () => <span className="sr-only">{tr('Acciones', 'Actions')}</span>,
          cell: (info) => {
            const suggestion = info.row.original
            const pending = busy(suggestion)
            return (
              <div className="learn-actions">
                <button
                  type="button"
                  className="secondary sm"
                  disabled={pending}
                  onClick={() => apply.mutate(suggestion)}
                  title={tr(`Crear el pedido de ${suggestion.customerName}`, `Create the order for ${suggestion.customerName}`)}
                >
                  {apply.isPending && apply.variables?.locationId === suggestion.locationId ? <ButtonSpinner /> : <Check />}
                  {tr('Crear pedido', 'Create order')}
                </button>
                <button
                  type="button"
                  className="link"
                  disabled={pending}
                  onClick={() => dismiss.mutate(suggestion)}
                  aria-label={tr(
                    `Descartar el pedido esperado de ${suggestion.customerName}`,
                    `Dismiss the expected order for ${suggestion.customerName}`,
                  )}
                >
                  <X />
                  {tr('Descartar', 'Dismiss')}
                </button>
              </div>
            )
          },
          meta: { align: 'end' },
        }),
      ]),
    // Rebuilt when a row starts or stops saving, so its buttons show it
    [apply.isPending, apply.variables, dismiss.isPending, dismiss.variables, forecast.data?.dimensions],
  )

  if (!allowed) {
    return null
  }
  return (
    <section className="results-section">
      <div className="results-section-head">
        <h2>
          <PackageSearch /> {tr('Pedidos esperados', 'Expected orders')}
        </h2>
        <p className="muted">
          {tr(
            'Clientes que suelen pedir ese día y aún no lo hacen, por su costumbre en ese día de la semana (semanal o quincenal) o por cada cuánto piden. Crear pedido usa las cantidades esperadas; puedes editarlo después.',
            'Customers who usually order that day and have not yet, by their habit on that weekday (weekly or fortnightly) or by how often they order. Create order uses the expected quantities; you can edit it afterwards.',
          )}
        </p>
        <label className="demand-date">
          {tr('Día', 'Day')}
          <input
            type="date"
            value={date}
            min={today()}
            max={addDays(today(), 7)}
            onChange={(event) => event.target.value && setDate(event.target.value)}
          />
        </label>
      </div>
      <ErrorMessage error={forecast.error ?? apply.error ?? dismiss.error} />
      {forecast.data && <AccuracyNote accuracy={forecast.data.accuracy} />}
      <DataTable
        columns={columns}
        data={forecast.data?.suggestions ?? []}
        rowKey={(row) => row.locationId}
        loading={forecast.isPending}
        emptyIcon={PackageSearch}
        emptyTitle={tr('Nadie más se espera ese día', 'Nobody else is expected that day')}
        empty={tr('Los clientes con costumbre ya pidieron, o aún hay pocas semanas de historial.', 'Customers with a habit already ordered, or there are still few weeks of history.')}
      />
    </section>
  )
}

/** How the forecast did over the last four weeks, against repeating last week's orders. */
function AccuracyNote({ accuracy }: { accuracy: DemandAccuracy }) {
  if (accuracy.ordered === 0) {
    return null
  }
  if (accuracy.suggested === 0) {
    // Nothing was expected yet, so there is no hit rate or error to speak of
    return (
      <p className="demand-accuracy muted">
        {tr(
          `Últimas cuatro semanas: ${integer(accuracy.ordered)} pedidos, aún sin una costumbre clara que esperar. Hace falta más historial por cliente.`,
          `Last four weeks: ${integer(accuracy.ordered)} orders, still without a clear habit to expect. More history per customer is needed.`,
        )}
      </p>
    )
  }
  const better =
    accuracy.wape != null && accuracy.naiveWape != null && accuracy.naiveWape > 0
      ? Math.round((1 - accuracy.wape / accuracy.naiveWape) * 100)
      : null
  return (
    <p className="demand-accuracy muted">
      {tr(
        `Últimas cuatro semanas: de ${integer(accuracy.suggested)} pedidos esperados, ${share(accuracy.precision)} se pidieron; cubrió ${share(accuracy.recall)} de los ${integer(accuracy.ordered)} que hubo.`,
        `Last four weeks: of ${integer(accuracy.suggested)} expected orders, ${share(accuracy.precision)} were ordered; it covered ${share(accuracy.recall)} of the ${integer(accuracy.ordered)} there were.`,
      )}
      {better != null &&
        (better > 0
          ? tr(
              ` En cantidades erró ${better} % menos que repetir lo de la semana pasada.`,
              ` On quantities it was ${better} % less off than repeating last week.`,
            )
          : tr(
              ' En cantidades aún no mejora a repetir lo de la semana pasada.',
              ' On quantities it does not yet beat repeating last week.',
            ))}
    </p>
  )
}
