import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { MapIcon, MapPinned, Pencil, Plus } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { fleet } from '../api/endpoints'
import { useSession } from '../api/session'
import type { DeliveryZoneView } from '../api/types'
import { ArchiveButton } from '../components/ArchiveButton'
import { useToast } from '../components/toast'
import { ButtonSpinner, EmptyState, ErrorMessage, Field, Modal, Skeleton } from '../components/ui'
import { canAdminister } from '../lib/labels'
import { ZoneDrawer, ZonesOverview, type Corner } from './ZonesTab'
import './zones.css'
import { tr } from '../lib/i18n'

/** The colors offered when drawing a zone; the server picks the next one when none is chosen. */
export const ZONE_COLORS = ['#2f6fde', '#1a7f37', '#bf8700', '#8250df', '#cf222e', '#0f7b8a', '#bc4c00', '#6e7781']

export function useDeliveryZones(enabled = true) {
  return useQuery({ queryKey: ['delivery-zones'], queryFn: fleet.deliveryZones, staleTime: 60_000, enabled })
}

/**
 * The areas the operation is split into for reporting. Results break down by the zone each stop falls in; unlike
 * restricted zones they keep no vehicle out.
 */
export function DeliveryZones() {
  const session = useSession()
  const zones = useDeliveryZones()
  const admin = canAdminister(session.role)
  const [editing, setEditing] = useState<DeliveryZoneView | 'new' | null>(null)
  const [highlighted, setHighlighted] = useState<string | null>(null)

  return (
    <>
      <div className="zones-intro">
        <div>
          <h2>{tr('Zonas de reparto', 'Delivery zones')}</h2>
          <p className="muted">
            {tr(
              'Cómo se divide la operación (norte, centro, parque industrial). Resultados se desglosa por la zona donde cae cada parada; no impiden que ningún vehículo entre.',
              'How the operation is split (north, downtown, industrial park). Results breaks down by the zone each stop falls in; they do not keep any vehicle out.',
            )}
          </p>
        </div>
        {admin && (
          <button type="button" onClick={() => setEditing('new')}>
            <Plus />
            {tr('Dibujar zona', 'Draw zone')}
          </button>
        )}
      </div>
      {zones.isLoading ? (
        <div className="zones-loading">
          <Skeleton height={120} />
          <Skeleton height={120} />
        </div>
      ) : zones.error ? (
        <ErrorMessage error={zones.error} />
      ) : (zones.data ?? []).length === 0 ? (
        <EmptyState
          icon={MapIcon}
          title={tr('Sin zonas de reparto', 'No delivery zones')}
          action={
            admin ? (
              <button type="button" onClick={() => setEditing('new')}>
                <Plus />
                {tr('Dibujar la primera', 'Draw the first one')}
              </button>
            ) : undefined
          }
        >
          {tr(
            'Dibuja las áreas en que repartes para ver entregas a tiempo, fallos y precisión de la ETA por zona.',
            'Draw the areas you deliver in to see on-time deliveries, failures and ETA accuracy by zone.',
          )}
        </EmptyState>
      ) : (
        <div className="zones-layout">
          <ul className="zone-list">
            {zones.data!.map((zone) => (
              <li
                key={zone.id}
                className={highlighted === zone.id ? 'active' : undefined}
                onMouseEnter={() => setHighlighted(zone.id)}
                onMouseLeave={() => setHighlighted(null)}
              >
                <div className="zone-card-head">
                  <span className="zone-swatch solid" style={{ ['--zone-color' as string]: zone.color }} aria-hidden />
                  <strong>{zone.name}</strong>
                  {admin && (
                    <button
                      type="button"
                      className="icon-button"
                      title={tr(`Editar ${zone.name}`, `Edit ${zone.name}`)}
                      aria-label={tr(`Editar ${zone.name}`, `Edit ${zone.name}`)}
                      onClick={() => setEditing(zone)}
                    >
                      <Pencil />
                    </button>
                  )}
                </div>
                <span className="muted">{tr(`${zone.area.length} esquinas`, `${zone.area.length} corners`)}</span>
              </li>
            ))}
          </ul>
          <ZonesOverview
            zones={zones.data!}
            highlighted={highlighted}
            onPick={admin ? setEditing : undefined}
            dashed={false}
          />
        </div>
      )}
      {editing && (
        <DeliveryZoneDialog zone={editing === 'new' ? undefined : editing} onClose={() => setEditing(null)} />
      )}
    </>
  )
}

function DeliveryZoneDialog({ zone, onClose }: { zone?: DeliveryZoneView; onClose: () => void }) {
  const toast = useToast()
  const queryClient = useQueryClient()
  const zones = useDeliveryZones()
  const [name, setName] = useState(zone?.name ?? '')
  const [area, setArea] = useState<Corner[]>(zone?.area ?? [])
  // A new zone takes the first color no other zone uses
  const [color, setColor] = useState(
    zone?.color ??
      ZONE_COLORS.find((candidate) => !(zones.data ?? []).some((other) => other.color === candidate)) ??
      ZONE_COLORS[0],
  )

  const refresh = () => {
    void queryClient.invalidateQueries({ queryKey: ['delivery-zones'] })
    void queryClient.invalidateQueries({ queryKey: ['analytics'] })
  }
  const save = useMutation({
    mutationFn: () => {
      const body = { name: name.trim(), color, area }
      return zone ? fleet.updateDeliveryZone(zone.id, body) : fleet.createDeliveryZone(body)
    },
    onSuccess: () => {
      refresh()
      toast.success(zone ? tr('Zona guardada', 'Zone saved') : tr('Zona creada', 'Zone created'))
      onClose()
    },
  })

  const problem = area.length < 3 ? tr('Marca al menos tres esquinas en el mapa.', 'Mark at least three corners on the map.') : null
  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (!problem) {
      save.mutate()
    }
  }

  return (
    <Modal
      title={zone ? tr('Editar zona de reparto', 'Edit delivery zone') : tr('Nueva zona de reparto', 'New delivery zone')}
      description={tr(
        'Haz clic en el mapa para marcar las esquinas en orden; la zona se cierra sola. Si dos zonas se enciman, la parada cuenta en la primera por nombre.',
        'Click on the map to mark the corners in order; the zone closes by itself. If two zones overlap, the stop counts in the first one by name.',
      )}
      icon={MapPinned}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={submit}>
        <Field
          label={tr('Nombre', 'Name')}
          hint={tr('Como la conoce el equipo, p. ej. «Norte» o «San Nicolás».', 'As the team knows it, e.g. “North” or “San Nicolás”.')}
        >
          <input required maxLength={80} value={name} onChange={(event) => setName(event.target.value)} />
        </Field>
        <fieldset className="zone-colors">
          <legend>Color</legend>
          {ZONE_COLORS.map((candidate) => (
            <label key={candidate} className="zone-color" title={candidate}>
              <input
                type="radio"
                name="zone-color"
                value={candidate}
                checked={color === candidate}
                onChange={() => setColor(candidate)}
              />
              <span style={{ background: candidate }} aria-hidden />
              <span className="sr-only">{candidate}</span>
            </label>
          ))}
        </fieldset>
        <div className="span-all">
          <ZoneDrawer area={area} onChange={setArea} color={color} />
        </div>
        <div className="span-all">
          {problem && area.length > 0 && <p className="text-warning zone-problem">{problem}</p>}
          <ErrorMessage error={save.error} />
        </div>
        <div className="actions span-all">
          {zone && (
            <ArchiveButton
              what={tr('zona', 'zone')}
              doneTitle={tr('Zona archivada', 'Zone archived')}
              run={() => fleet.archiveDeliveryZone(zone.id)}
              onDone={() => {
                refresh()
                onClose()
              }}
            />
          )}
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={save.isPending || !name.trim() || !!problem}>
            {save.isPending && <ButtonSpinner />}
            {tr('Guardar zona', 'Save zone')}
          </button>
        </div>
      </form>
    </Modal>
  )
}
