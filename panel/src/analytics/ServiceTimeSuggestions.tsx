import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowDown, ArrowUp, Check, Timer, X } from 'lucide-react'
import { useMemo } from 'react'
import { analytics, customers } from '../api/endpoints'
import { useSession } from '../api/session'
import type { ServiceTimeSuggestion } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage } from '../components/ui'
import { integer } from '../lib/format'
import { canPlan } from '../lib/labels'
import { dayLabel } from './charts'
import { locale, tr } from '../lib/i18n'

const helper = columnHelper<ServiceTimeSuggestion>()

/** "12 min", "7.5 min" */
export function minutes(value: number): string {
  return `${value.toLocaleString(locale, { maximumFractionDigits: 1 })} min`
}

/** "+10 min" or "−3 min" against what plans use now. */
export function change(suggestion: Pick<ServiceTimeSuggestion, 'currentMinutes' | 'suggestedMinutes'>): string {
  const difference = Math.round(suggestion.suggestedMinutes - suggestion.currentMinutes)
  return `${difference > 0 ? '+' : '−'}${Math.abs(difference)} min`
}

/**
 * Places whose last deliveries take noticeably longer or shorter than plans assume. Applying one changes the place's
 * service time, which the next plans use; dismissing hides it until the visits say something else.
 */
export function ServiceTimeSuggestions() {
  const session = useSession()
  const allowed = canPlan(session.role)
  const toast = useToast()
  const queryClient = useQueryClient()
  const suggestions = useQuery({
    queryKey: ['analytics', 'service-times'],
    queryFn: analytics.serviceTimeSuggestions,
    enabled: allowed,
  })
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['analytics', 'service-times'] })
  const apply = useMutation({
    mutationFn: (suggestion: ServiceTimeSuggestion) =>
      customers.setServiceTime(suggestion.locationId, suggestion.suggestedMinutes),
    onSuccess: (_, suggestion) => {
      refresh()
      void queryClient.invalidateQueries({ queryKey: ['customer', suggestion.customerId] })
      toast.success(
        `${suggestion.customerName}: ${minutes(suggestion.suggestedMinutes)}`,
        tr('Los próximos planes usan este tiempo de servicio.', 'Upcoming plans use this service time.'),
      )
    },
  })
  const dismiss = useMutation({
    mutationFn: (suggestion: ServiceTimeSuggestion) => analytics.dismissServiceTime(suggestion.locationId),
    onSuccess: refresh,
  })
  const busy = (suggestion: ServiceTimeSuggestion) =>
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
        helper.accessor('currentMinutes', {
          header: tr('Plan usa', 'Plan uses'),
          cell: (info) => minutes(info.getValue()),
          meta: { align: 'end' },
        }),
        helper.accessor('suggestedMinutes', {
          header: tr('Tardan', 'They take'),
          cell: (info) => {
            const longer = info.getValue() > info.row.original.currentMinutes
            return (
              <span className="learn-suggested">
                <strong>{minutes(info.getValue())}</strong>
                <span className="learn-change">
                  {longer ? <ArrowUp aria-hidden /> : <ArrowDown aria-hidden />}
                  {change(info.row.original)}
                </span>
              </span>
            )
          },
          meta: { align: 'end' },
        }),
        helper.display({
          id: 'range',
          header: tr('La mitad, entre', 'Middle half, between'),
          cell: (info) => `${minutes(info.row.original.lowMinutes)} ${tr('y', 'and')} ${minutes(info.row.original.highMinutes)}`,
          meta: { align: 'end' },
        }),
        helper.accessor('visits', {
          header: tr('Visitas', 'Visits'),
          cell: (info) => integer(info.getValue()),
          meta: { align: 'end' },
        }),
        helper.accessor('lastVisit', {
          header: tr('Última', 'Last'),
          cell: (info) => (info.getValue() ? dayLabel(info.getValue()!) : '—'),
          meta: { align: 'end' },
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
                  title={tr(
                    `Planear ${suggestion.customerName} con ${minutes(suggestion.suggestedMinutes)}`,
                    `Plan ${suggestion.customerName} with ${minutes(suggestion.suggestedMinutes)}`,
                  )}
                >
                  {apply.isPending && apply.variables?.locationId === suggestion.locationId ? <ButtonSpinner /> : <Check />}
                  {tr('Aplicar', 'Apply')}
                </button>
                <button
                  type="button"
                  className="link"
                  disabled={pending}
                  onClick={() => dismiss.mutate(suggestion)}
                  aria-label={tr(`Descartar la sugerencia de ${suggestion.customerName}`, `Dismiss the suggestion for ${suggestion.customerName}`)}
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
    [apply.isPending, apply.variables, dismiss.isPending, dismiss.variables],
  )

  if (!allowed) {
    return null
  }
  return (
    <section className="results-section">
      <div className="results-section-head">
        <h2>
          <Timer /> {tr('Tiempos de servicio aprendidos', 'Learned service times')}
        </h2>
        <p className="muted">
          {tr(
            'Lugares donde las últimas entregas (hasta 20, con al menos 5) tardan bastante más o menos de lo que el plan supone, de la llegada a la prueba de entrega. Aplicar cambia el tiempo del lugar para los próximos planes.',
            'Places where the latest deliveries (up to 20, at least 5) take much more or less than the plan assumes, from arrival to proof of delivery. Apply changes the place’s time for upcoming plans.',
          )}
        </p>
      </div>
      <ErrorMessage error={suggestions.error ?? apply.error ?? dismiss.error} />
      <DataTable
        columns={columns}
        data={suggestions.data ?? []}
        rowKey={(row) => row.locationId}
        loading={suggestions.isPending}
        emptyIcon={Timer}
        emptyTitle={tr('Sin cambios que sugerir', 'No changes to suggest')}
        empty={tr('Los tiempos del plan coinciden con lo que tardan las entregas, o aún hay pocas visitas por lugar.', 'The plan times match how long deliveries take, or there are still few visits per place.')}
      />
    </section>
  )
}
