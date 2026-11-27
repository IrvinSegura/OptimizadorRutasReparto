import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowRightLeft, CircleDollarSign, Clock, Lock, MapPinOff, Milestone, Sparkles, TriangleAlert } from 'lucide-react'
import { useState } from 'react'
import { plans } from '../api/endpoints'
import type { PlacementOutcome, ScenarioDetail, StopPlacements, VehiclePlacements } from '../api/types'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, ErrorMessage, Modal, Spinner } from '../components/ui'
import { distance, duration, money } from '../lib/format'
import { VIOLATIONS } from '../lib/labels'
import { breaksRules, outcomeAt, signed } from './drag-drop'
import '../components/insertion-options.css'
import { tr } from '../lib/i18n'

/** Where the stop goes: a vehicle and its place there, or out of the plan (vehicleId null). */
interface Choice {
  vehicleId: string | null
  position: number
}

/**
 * Moves a stop of a draft by hand: every vehicle with the best place on it for the stop and what the whole plan would
 * cost then, against what it costs now. The stop is fixed to its new vehicle unless the person says otherwise, so
 * optimizing again keeps it there.
 */
export function MoveStopDialog({
  scenarioId,
  visitId,
  currency,
  initial,
  onClose,
}: {
  scenarioId: string
  visitId: string
  currency: string
  /** The place to show chosen, e.g. where it was dropped on the map; the best one otherwise */
  initial?: { vehicleId: string; position: number }
  onClose: () => void
}) {
  const placements = useQuery({
    queryKey: ['plan', scenarioId, 'placements', visitId],
    queryFn: () => plans.placements(scenarioId, visitId),
    staleTime: 0,
    // What it says only holds for the plan as it is now
    gcTime: 0,
  })
  const [choice, setChoice] = useState<Choice | null>(initial ?? null)
  const [pin, setPin] = useState(true)

  const data = placements.data
  const chosen: Choice | null = choice ?? (data ? bestChoice(data) : null)
  const chosenVehicle = data?.vehicles.find((vehicle) => vehicle.vehicleId === chosen?.vehicleId) ?? null
  const unchanged =
    data !== undefined &&
    chosen !== null &&
    chosen.vehicleId === data.vehicleId &&
    (chosen.vehicleId === null || chosen.position === data.position)

  const move = useMoveStop(scenarioId, onClose)

  return (
    <Modal
      title={data ? tr(`Mover ${data.customerName}`, `Move ${data.customerName}`) : tr('Mover parada', 'Move stop')}
      description={data ? whereNow(data) : undefined}
      icon={ArrowRightLeft}
      onClose={onClose}
      wide
    >
      <div className="stack">
        {placements.isPending ? (
          <Spinner label={tr('Probando la parada en cada camión…', 'Trying the stop in each truck…')} />
        ) : placements.error || !data ? (
          <ErrorMessage error={placements.error} />
        ) : (
          <>
            <ul className="insertion-list" role="radiogroup" aria-label={tr('A dónde moverla', 'Where to move it')}>
              {data.vehicles.map((vehicle, index) => (
                <VehicleCard
                  key={vehicle.vehicleId}
                  vehicle={vehicle}
                  data={data}
                  currency={currency}
                  recommended={index === 0}
                  selected={chosen?.vehicleId === vehicle.vehicleId}
                  onSelect={() =>
                    setChoice({ vehicleId: vehicle.vehicleId, position: vehicle.positions[vehicle.best].position })
                  }
                />
              ))}
              <li>
                <button
                  type="button"
                  role="radio"
                  aria-checked={chosen?.vehicleId === null}
                  className={`insertion-option${chosen?.vehicleId === null ? ' selected' : ''}`}
                  onClick={() => setChoice({ vehicleId: null, position: -1 })}
                >
                  <span className="insertion-head">
                    <MapPinOff size={16} />
                    <strong>{tr('Dejar fuera del plan', 'Leave out of the plan')}</strong>
                    {data.vehicleId === null && <Badge>{tr('Aquí está', 'It is here')}</Badge>}
                  </span>
                  <Facts outcome={data.leftOut} data={data} currency={currency} />
                  <span className="insertion-note muted">
                    Sus pedidos no salen en este plan; quedan pendientes al publicarlo.
                  </span>
                </button>
              </li>
            </ul>

            {chosenVehicle && chosen && (
              <div className="move-place">
                <label className="field">
                  <span className="field-label">{tr(`Lugar en ${chosenVehicle.vehicleName}`, `Place in ${chosenVehicle.vehicleName}`)}</span>
                  <select
                    value={chosen.position}
                    onChange={(event) => setChoice({ vehicleId: chosenVehicle.vehicleId, position: Number(event.target.value) })}
                  >
                    {chosenVehicle.positions.map((outcome) => (
                      <option key={outcome.position} value={outcome.position}>
                        {placeLabel(outcome, chosenVehicle, data, currency)}
                      </option>
                    ))}
                  </select>
                </label>
                <label className="check">
                  <input type="checkbox" checked={pin} onChange={(event) => setPin(event.target.checked)} />
                  {tr(
                    `Fijarla a ${chosenVehicle.vehicleName}: al optimizar de nuevo se queda en ese camión`,
                    `Pin it to ${chosenVehicle.vehicleName}: optimizing again keeps it in that truck`,
                  )}
                </label>
              </div>
            )}
          </>
        )}
        <ErrorMessage error={move.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Volver', 'Back')}
          </button>
          {data && chosen && (
            <button
              type="button"
              className={breaksRules(outcomeAt(data, chosen.vehicleId, chosen.position), data) ? 'danger' : undefined}
              disabled={move.isPending || unchanged}
              onClick={() =>
                move.mutate({
                  visitId,
                  customerName: data.customerName,
                  vehicleId: chosen.vehicleId,
                  vehicleName: chosenVehicle?.vehicleName ?? null,
                  position: chosen.position,
                  pin,
                })
              }
            >
              {move.isPending && <ButtonSpinner />}
              {chosen.vehicleId === null
                ? tr('Dejar fuera', 'Leave out')
                : unchanged
                  ? tr('Ya está ahí', 'It is already there')
                  : tr(`Mover a ${chosenVehicle?.vehicleName ?? 'ese camión'}`, `Move to ${chosenVehicle?.vehicleName ?? 'that truck'}`)}
            </button>
          )}
        </div>
      </div>
    </Modal>
  )
}

/** A stop going to a vehicle and place, or out of the plan (vehicleId null), with the names for the toast. */
export interface MoveRequest {
  visitId: string
  customerName: string
  vehicleId: string | null
  vehicleName: string | null
  position: number
  pin: boolean
}

/**
 * Moves a stop of a draft and puts the scenario it answers in place; the plan's lines and explanation follow.
 */
export function useMoveStop(scenarioId: string, onDone: () => void) {
  const toast = useToast()
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: (move: MoveRequest) =>
      plans.moveStop(scenarioId, move.visitId, {
        vehicleId: move.vehicleId,
        position: move.vehicleId === null ? null : move.position,
        pin: move.vehicleId !== null && move.pin,
      }),
    onSuccess: (detail: ScenarioDetail, move) => {
      queryClient.setQueryData(['plan', scenarioId], detail)
      void queryClient.invalidateQueries({ queryKey: ['plan', scenarioId, 'explanation'] })
      void queryClient.invalidateQueries({ queryKey: ['plan', scenarioId, 'geometry'] })
      void queryClient.invalidateQueries({ queryKey: ['plans'] })
      toast.success(
        move.vehicleId === null
          ? tr(`${move.customerName} quedó fuera del plan`, `${move.customerName} was left out of the plan`)
          : tr(
              `${move.customerName}: parada ${move.position + 1} de ${move.vehicleName ?? 'su camión'}`,
              `${move.customerName}: stop ${move.position + 1} of ${move.vehicleName ?? 'its truck'}`,
            ),
          move.vehicleId !== null && move.pin
            ? tr('Quedó fijada: al optimizar de nuevo se queda en ese camión.', 'It is pinned: optimizing again keeps it in that truck.')
            : undefined,
      )
      onDone()
    },
  })
}

function VehicleCard({
  vehicle,
  data,
  currency,
  recommended,
  selected,
  onSelect,
}: {
  vehicle: VehiclePlacements
  data: StopPlacements
  currency: string
  recommended: boolean
  selected: boolean
  onSelect: () => void
}) {
  const best = vehicle.positions[vehicle.best]
  const broken = vehicle.newlyBroken.length > 0
  return (
    <li>
      <button
        type="button"
        role="radio"
        aria-checked={selected}
        className={`insertion-option${selected ? ' selected' : ''}${broken ? ' warn' : ''}`}
        onClick={onSelect}
      >
        <span className="insertion-head">
          <strong>{vehicle.vehicleName}</strong>
          <span className="muted">{vehicle.driverName ?? tr('Sin chofer', 'No driver')}</span>
          {vehicle.vehicleId === data.vehicleId && <Badge>{tr('Aquí está', 'It is here')}</Badge>}
          {vehicle.locked && (
            <Badge tone="info">
              <Lock size={12} /> {tr('Ruta fija', 'Locked route')}
            </Badge>
          )}
          {recommended && (
            <Badge tone={broken ? 'warning' : 'success'}>
              <Sparkles size={12} /> {tr('Mejor opción', 'Best option')}
            </Badge>
          )}
        </span>
        <span className="insertion-where">{whereLabel(best)}</span>
        <Facts outcome={best} data={data} currency={currency} />
        {broken && (
          <ul className="insertion-problems">
            {vehicle.newlyBroken.map((kind) => (
              <li key={kind}>
                <TriangleAlert size={14} /> {VIOLATIONS[kind]}
              </li>
            ))}
          </ul>
        )}
        {vehicle.locked && vehicle.vehicleId !== data.vehicleId && (
          <span className="insertion-note muted">
            {tr('La ruta está fija: el cambio la deja así al optimizar de nuevo.', 'The route is locked: the change keeps it like this when optimizing again.')}
          </span>
        )}
      </button>
    </li>
  )
}

// What the whole plan would cost with the stop there, against what it costs now
export function Facts({ outcome, data, currency }: { outcome: PlacementOutcome; data: StopPlacements; currency: string }) {
  const late = outcome.lateStops - data.kpis.lateStops
  return (
    <span className="insertion-facts muted">
      <span>
        <CircleDollarSign size={14} /> {signed(outcome.costCents - data.kpis.costCents, (value) => money(value, currency))}
      </span>
      <span>
        <Milestone size={14} /> {signed(outcome.distanceMeters - data.kpis.distanceMeters, distance)}
      </span>
      <span>
        <Clock size={14} /> {signed(outcome.workSeconds - data.kpis.workSeconds, duration)}
      </span>
      {late !== 0 && (
        <span>
          <TriangleAlert size={14} /> {late > 0 ? `+${late}` : late}{' '}
          {Math.abs(late) === 1 ? tr('parada tarde', 'late stop') : tr('paradas tarde', 'late stops')}
        </span>
      )}
    </span>
  )
}

function bestChoice(data: StopPlacements): Choice | null {
  const first = data.vehicles[0]
  return first ? { vehicleId: first.vehicleId, position: first.positions[first.best].position } : null
}

function whereNow(data: StopPlacements): string {
  const refs = data.orderRefs.join(', ')
  if (data.vehicleId === null) {
    return tr(`${refs} · ahora está fuera del plan`, `${refs} · now out of the plan`)
  }
  const vehicle = data.vehicles.find((candidate) => candidate.vehicleId === data.vehicleId)
  return tr(
    `${refs} · ahora es la parada ${data.position + 1} de ${vehicle?.vehicleName ?? 'su camión'}${data.pinned ? ' (fijada)' : ''}`,
    `${refs} · now stop ${data.position + 1} of ${vehicle?.vehicleName ?? 'its truck'}${data.pinned ? ' (pinned)' : ''}`,
  )
}

export function whereLabel(outcome: PlacementOutcome): string {
  return outcome.afterCustomer
    ? tr(`Parada ${outcome.position + 1}, después de ${outcome.afterCustomer}`, `Stop ${outcome.position + 1}, after ${outcome.afterCustomer}`)
    : tr('Primera parada de la ruta', 'First stop of the route')
}

function placeLabel(outcome: PlacementOutcome, vehicle: VehiclePlacements, data: StopPlacements, currency: string): string {
  const parts = [whereLabel(outcome), signed(outcome.costCents - data.kpis.costCents, (value) => money(value, currency))]
  if (outcome.position === vehicle.positions[vehicle.best].position) {
    parts.push(tr('la mejor', 'the best'))
  }
  if (outcome.current) {
    parts.push(tr('donde está', 'where it is'))
  }
  if (breaksRules(outcome, data)) {
    parts.push(tr('rompe reglas', 'breaks rules'))
  }
  return parts.join(' · ')
}
