import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, ExternalLink, MapPinned, X } from 'lucide-react'
import { useMemo } from 'react'
import { analytics, customers } from '../api/endpoints'
import { useSession } from '../api/session'
import type { LocationSuggestion } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage } from '../components/ui'
import { distance, integer } from '../lib/format'
import { canPlan } from '../lib/labels'
import { dayLabel } from './charts'
import { tr } from '../lib/i18n'

const helper = columnHelper<LocationSuggestion>()
const QUERY_KEY = ['analytics', 'locations']

/** A map with both points, to see the move before applying it. */
export function mapLink(suggestion: LocationSuggestion): string {
  const { suggestedLatitude: lat, suggestedLongitude: lon } = suggestion
  return `https://www.openstreetmap.org/directions?route=${suggestion.currentLatitude}%2C${suggestion.currentLongitude}%3B${lat}%2C${lon}#map=18/${lat}/${lon}`
}

/**
 * Places whose last proofs of delivery were recorded, together, noticeably away from the place's point: the back
 * door, the loading dock, a pin on the wrong block. Applying moves the point, which the next plans and the geofence
 * use; dismissing hides it until the proofs move somewhere else.
 */
export function LocationSuggestions() {
  const session = useSession()
  const allowed = canPlan(session.role)
  const toast = useToast()
  const queryClient = useQueryClient()
  const suggestions = useQuery({ queryKey: QUERY_KEY, queryFn: analytics.locationSuggestions, enabled: allowed })
  const refresh = () => void queryClient.invalidateQueries({ queryKey: QUERY_KEY })
  const apply = useMutation({
    mutationFn: (suggestion: LocationSuggestion) =>
      customers.placeOnMap(suggestion.locationId, suggestion.suggestedLatitude, suggestion.suggestedLongitude),
    onSuccess: (_, suggestion) => {
      refresh()
      void queryClient.invalidateQueries({ queryKey: ['customer', suggestion.customerId] })
      toast.success(
        tr(
          `${suggestion.customerName}: punto movido ${distance(suggestion.distanceMeters)}`,
          `${suggestion.customerName}: point moved ${distance(suggestion.distanceMeters)}`,
        ),
        tr('Los próximos planes y la geocerca usan el punto donde se entrega.', 'Upcoming plans and the geofence use the point where it is delivered.'),
      )
    },
  })
  const dismiss = useMutation({
    mutationFn: (suggestion: LocationSuggestion) => analytics.dismissLocation(suggestion.locationId),
    onSuccess: refresh,
  })
  const busy = (suggestion: LocationSuggestion) =>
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
              <span className="muted">{info.row.original.address}</span>
            </div>
          ),
        }),
        helper.accessor('distanceMeters', {
          header: tr('Entregan a', 'Delivered at'),
          cell: (info) => (
            <a href={mapLink(info.row.original)} target="_blank" rel="noreferrer" className="learn-map-link">
              {distance(info.getValue())} {tr('del punto', 'from the point')}
              <ExternalLink aria-hidden />
            </a>
          ),
          meta: { align: 'end' },
        }),
        helper.display({
          id: 'agreement',
          header: tr('Pruebas ahí', 'Proofs there'),
          cell: (info) => `${integer(info.row.original.agreeing)} ${tr('de', 'of')} ${integer(info.row.original.proofs)}`,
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
                    `Mover el punto de ${suggestion.customerName} adonde se entrega`,
                    `Move ${suggestion.customerName}’s point to where it is delivered`,
                  )}
                >
                  {apply.isPending && apply.variables?.locationId === suggestion.locationId ? (
                    <ButtonSpinner />
                  ) : (
                    <Check />
                  )}
                  {tr('Mover', 'Move')}
                </button>
                <button
                  type="button"
                  className="link"
                  disabled={pending}
                  onClick={() => dismiss.mutate(suggestion)}
                  aria-label={tr(
                    `Descartar la sugerencia de ubicación de ${suggestion.customerName}`,
                    `Dismiss the location suggestion for ${suggestion.customerName}`,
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
    [apply.isPending, apply.variables, dismiss.isPending, dismiss.variables],
  )

  if (!allowed) {
    return null
  }
  return (
    <section className="results-section">
      <div className="results-section-head">
        <h2>
          <MapPinned /> {tr('Ubicaciones aprendidas', 'Learned locations')}
        </h2>
        <p className="muted">
          {tr(
            'Lugares donde las últimas pruebas de entrega (hasta 8, con al menos 4) se registraron juntas y a más de 80 m del punto del cliente: otra puerta, el andén o un pin mal puesto. Mover cambia el punto para los próximos planes y para la geocerca.',
            'Places where the latest proofs of delivery (up to 8, at least 4) were recorded together and more than 80 m from the customer’s point: another door, the loading dock or a misplaced pin. Move changes the point for upcoming plans and for the geofence.',
          )}
        </p>
      </div>
      <ErrorMessage error={suggestions.error ?? apply.error ?? dismiss.error} />
      <DataTable
        columns={columns}
        data={suggestions.data ?? []}
        rowKey={(row) => row.locationId}
        loading={suggestions.isPending}
        emptyIcon={MapPinned}
        emptyTitle={tr('Sin ubicaciones que corregir', 'No locations to fix')}
        empty={tr('Las pruebas de entrega se registran cerca del punto de cada cliente, o aún hay pocas por lugar.', 'Proofs of delivery are recorded near each customer’s point, or there are still few per place.')}
      />
    </section>
  )
}
