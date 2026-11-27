import { Lock, MoveRight, TriangleAlert, X } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import type { StopPlacements } from '../api/types'
import { ButtonSpinner, ErrorMessage, Spinner } from '../components/ui'
import { breaksRules, outcomeAt, type DropTarget } from './drag-drop'
import { Facts, useMoveStop, whereLabel } from './MoveStopDialog'
import { tr } from '../lib/i18n'

/**
 * What dropping a stop on a route would do to the whole plan, to confirm it or look at every other place. Escape or
 * Cancelar leaves the plan as it was.
 */
export function DropCard({
  scenarioId,
  target,
  placements,
  error,
  currency,
  onMoreOptions,
  onClose,
}: {
  scenarioId: string
  target: DropTarget
  placements: StopPlacements | undefined
  error: unknown
  currency: string
  onMoreOptions: () => void
  onClose: () => void
}) {
  const [pin, setPin] = useState(true)
  const move = useMoveStop(scenarioId, onClose)

  useEffect(() => {
    const escape = (event: KeyboardEvent) => {
      if (event.key === 'Escape' && !move.isPending) {
        onClose()
      }
    }
    window.addEventListener('keydown', escape)
    return () => window.removeEventListener('keydown', escape)
  }, [onClose, move.isPending])

  const outcome = placements ? outcomeAt(placements, target.vehicleId, target.position) : undefined
  const vehicle = placements?.vehicles.find((candidate) => candidate.vehicleId === target.vehicleId)
  const sameRoute = placements?.vehicleId === target.vehicleId
  const breaks = placements !== undefined && breaksRules(outcome, placements)

  // Enter confirms the drop as soon as there is something to confirm
  const confirm = useRef<HTMLButtonElement>(null)
  const ready = outcome !== undefined
  useEffect(() => {
    if (ready) {
      confirm.current?.focus()
    }
  }, [ready])

  return (
    <div className="drop-card" role="dialog" aria-label={tr('Confirmar el cambio de la parada', 'Confirm the stop change')}>
      <div className="drop-card-head">
        <span className="drop-swatch" style={{ background: target.color }} aria-hidden />
        <strong>
          {placements ? placements.customerName : tr('Parada', 'Stop')} <MoveRight size={14} aria-hidden /> {target.vehicleName}
        </strong>
        <button type="button" className="icon-button" onClick={onClose} aria-label={tr('Cancelar', 'Cancel')} disabled={move.isPending}>
          <X />
        </button>
      </div>
      {!placements ? (
        error ? <ErrorMessage error={error} /> : <Spinner label={tr('Calculando el cambio…', 'Working out the change…')} />
      ) : !outcome ? (
        <p className="muted">{tr('Ese lugar ya no existe en la ruta; arrástrala de nuevo.', 'That spot no longer exists in the route; drag it again.')}</p>
      ) : (
        <>
          <p className="drop-where">
            {sameRoute
              ? tr(
                  `Cambia de lugar en su ruta: de la parada ${placements.position + 1} a la ${target.position + 1}`,
                  `Changes place in its route: from stop ${placements.position + 1} to ${target.position + 1}`,
                )
              : whereLabel(outcome)}
          </p>
          <Facts outcome={outcome} data={placements} currency={currency} />
          {breaks && (
            <p className="drop-warning">
              <TriangleAlert size={14} /> {tr('El plan rompería reglas que hoy cumple.', 'The plan would break rules it meets today.')}
            </p>
          )}
          {vehicle?.locked && !sameRoute && (
            <p className="drop-note muted">
              <Lock size={12} />{' '}
              {tr(
                `${vehicle.vehicleName} es una ruta fija: el cambio la deja así al optimizar de nuevo.`,
                `${vehicle.vehicleName} is a locked route: the change keeps it like this when optimizing again.`,
              )}
            </p>
          )}
          <label className="check">
            <input type="checkbox" checked={pin} onChange={(event) => setPin(event.target.checked)} />
            {tr(`Fijarla a ${target.vehicleName}`, `Pin it to ${target.vehicleName}`)}
          </label>
        </>
      )}
      <ErrorMessage error={move.error} />
      <div className="actions">
        <button type="button" className="link" onClick={onMoreOptions} disabled={move.isPending}>
          {tr('Ver otras opciones', 'See other options')}
        </button>
        <button type="button" className="secondary" onClick={onClose} disabled={move.isPending}>
          {tr('Cancelar', 'Cancel')}
        </button>
        <button
          type="button"
          className={breaks ? 'danger' : undefined}
          ref={confirm}
          disabled={!placements || !outcome || move.isPending}
          onClick={() =>
            placements &&
            move.mutate({
              visitId: placements.visitId,
              customerName: placements.customerName,
              vehicleId: target.vehicleId,
              vehicleName: target.vehicleName,
              position: target.position,
              pin,
            })
          }
        >
          {move.isPending && <ButtonSpinner />}
          {tr('Mover', 'Move')}
        </button>
      </div>
    </div>
  )
}
