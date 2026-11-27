import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Clock, MapPinPlus, Milestone, Route as RouteIcon, Sparkles, TriangleAlert, Weight } from 'lucide-react'
import { useState } from 'react'
import { dispatch } from '../api/endpoints'
import type { CapacityDimension, InsertionOption, InsertionOptions, OrderView } from '../api/types'
import { distance, duration, fromBaseUnits, quantity, timeOfDay } from '../lib/format'
import { ROUTE_STATUS, ROUTE_TONE, SKILLS } from '../lib/labels'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, Empty, ErrorMessage, Modal, Spinner } from '../components/ui'
import '../components/insertion-options.css'
import { locale, tr } from '../lib/i18n'

/**
 * Puts a last-minute order on a route already published, even one on the street. Every route of the day is offered
 * with the best place on it for the new stop and what that costs; the best one comes first and is picked already.
 */
export function AddToRouteDialog({
  order,
  onClose,
  onDone,
}: {
  order: Pick<OrderView, 'id' | 'externalRef' | 'customerName' | 'serviceDate'>
  onClose: () => void
  onDone?: () => void
}) {
  const toast = useToast()
  const queryClient = useQueryClient()
  const options = useQuery({
    queryKey: ['insertion-options', order.id],
    queryFn: () => dispatch.insertionOptions(order.id),
    // Routes move while the dialog is open: what it shows must be what will happen
    staleTime: 0,
    refetchInterval: 60_000,
  })
  const [chosen, setChosen] = useState<string | null>(null)
  const selected =
    options.data?.options.find((option) => option.routeId === chosen) ?? options.data?.options[0] ?? null

  const add = useMutation({
    mutationFn: (routeId: string) => dispatch.addToRoute(order.id, routeId),
    onSuccess: () => {
      toast.success(
        tr(
          `Pedido ${order.externalRef} agregado a ${selected?.vehicleName ?? 'la ruta'}`,
          `Order ${order.externalRef} added to ${selected?.vehicleName ?? 'the route'}`,
        ),
        tr('Al chofer le llega el aviso de nueva parada.', 'The driver gets the new stop notice.'),
      )
      void queryClient.invalidateQueries({ queryKey: ['orders'] })
      void queryClient.invalidateQueries({ queryKey: ['order-stop', order.id] })
      void queryClient.invalidateQueries({ queryKey: ['routes'] })
      void queryClient.invalidateQueries({ queryKey: ['route'] })
      void queryClient.invalidateQueries({ queryKey: ['plan'] })
      onDone?.()
      onClose()
    },
  })

  return (
    <Modal
      title={tr(`Agregar ${order.externalRef} a una ruta`, `Add ${order.externalRef} to a route`)}
      description={tr(
        `${order.customerName} · el sistema busca el mejor lugar en cada camión del día`,
        `${order.customerName} · the system looks for the best spot in each truck of the day`,
      )}
      icon={MapPinPlus}
      onClose={onClose}
      wide
    >
      <div className="stack">
        {options.isPending ? (
          <Spinner label={tr('Calculando en qué camión cabe mejor…', 'Working out which truck fits it best…')} />
        ) : options.error ? (
          <ErrorMessage error={options.error} />
        ) : options.data.options.length === 0 ? (
          <Empty icon={RouteIcon}>
            {tr(
              'No hay rutas publicadas para ese día. Inclúyelo en un escenario desde Planificación y publícalo.',
              'There are no published routes for that day. Include it in a scenario from Planning and publish it.',
            )}
          </Empty>
        ) : (
          <ul className="insertion-list" role="radiogroup" aria-label={tr('Rutas posibles', 'Possible routes')}>
            {options.data.options.map((option) => (
              <OptionCard
                key={option.routeId}
                option={option}
                data={options.data}
                selected={selected?.routeId === option.routeId}
                onSelect={() => setChosen(option.routeId)}
              />
            ))}
          </ul>
        )}
        <ErrorMessage error={add.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Volver', 'Back')}
          </button>
          {selected && (
            <button
              type="button"
              className={selected.feasible ? undefined : 'danger'}
              disabled={add.isPending}
              onClick={() => add.mutate(selected.routeId)}
            >
              {add.isPending && <ButtonSpinner />}
              {selected.feasible
                ? tr(`Agregar a ${selected.vehicleName}`, `Add to ${selected.vehicleName}`)
                : tr(`Agregar a ${selected.vehicleName} de todos modos`, `Add to ${selected.vehicleName} anyway`)}
            </button>
          )}
        </div>
      </div>
    </Modal>
  )
}

function OptionCard({
  option,
  data,
  selected,
  onSelect,
}: {
  option: InsertionOption
  data: InsertionOptions
  selected: boolean
  onSelect: () => void
}) {
  const problems = problemsOf(option, data)
  return (
    <li>
      <button
        type="button"
        role="radio"
        aria-checked={selected}
        className={`insertion-option${selected ? ' selected' : ''}${option.feasible ? '' : ' warn'}`}
        onClick={onSelect}
      >
        <span className="insertion-head">
          <strong>{option.vehicleName}</strong>
          <span className="muted">{option.driverName ?? tr('Sin chofer', 'No driver')}</span>
          <Badge tone={ROUTE_TONE[option.routeStatus]}>{ROUTE_STATUS[option.routeStatus]}</Badge>
          {option.recommended && (
            <Badge tone={option.feasible ? 'success' : 'warning'}>
              <Sparkles size={12} /> {tr('Recomendada', 'Recommended')}
            </Badge>
          )}
        </span>
        <span className="insertion-where">
          {option.afterCustomer
            ? tr(
                `Parada ${option.position} de las que faltan, después de ${option.afterCustomer}`,
                `Stop ${option.position} of the remaining ones, after ${option.afterCustomer}`,
              )
            : tr('Primera de las paradas que faltan', 'First of the remaining stops')}
        </span>
        <span className="insertion-facts muted">
          <span>
            <Clock size={14} /> {tr('llega', 'arrives')} ~{timeOfDay(option.arrivesAt)}
          </span>
          <span>
            <RouteIcon size={14} /> +{duration(Math.max(0, option.addedSeconds))}
          </span>
          <span>
            <Milestone size={14} /> +{distance(Math.max(0, option.addedMeters))}
          </span>
          {option.capacity && (
            <span>
              <Weight size={14} /> {loadOf(option.peakLoad, option.capacity, data.dimensions)}
            </span>
          )}
        </span>
        {problems.length > 0 && (
          <ul className="insertion-problems">
            {problems.map((problem) => (
              <li key={problem}>
                <TriangleAlert size={14} /> {problem}
              </li>
            ))}
          </ul>
        )}
        {option.routeStatus === 'STARTED' && (
          <span className="insertion-note muted">
            {tr(
              'La ruta ya salió: el pedido tiene que ir ya en el camión, o el chofer pasa por él.',
              'The route already left: the order has to be on the truck already, or the driver picks it up.',
            )}
          </span>
        )}
      </button>
    </li>
  )
}

function problemsOf(option: InsertionOption, data: InsertionOptions): string[] {
  const problems: string[] = []
  if (option.newStopLateSeconds > 0) {
    problems.push(
      tr(
        `Llega ${duration(option.newStopLateSeconds)} después del horario de ${data.customerName}.`,
        `Arrives ${duration(option.newStopLateSeconds)} after ${data.customerName}’s hours.`,
      ),
    )
  }
  if (option.stopsMadeLate > 0) {
    problems.push(
      option.stopsMadeLate === 1
        ? tr('Una parada que iba a tiempo llegaría tarde.', 'A stop that was on time would arrive late.')
        : tr(`${option.stopsMadeLate} paradas que iban a tiempo llegarían tarde.`, `${option.stopsMadeLate} stops that were on time would arrive late.`),
    )
  }
  if (option.overCapacity) {
    problems.push(tr('Se pasa de la capacidad del camión.', 'It goes over the truck’s capacity.'))
  }
  if (option.overShiftSeconds > 0) {
    problems.push(
      tr(
        `Regresa ${duration(option.overShiftSeconds)} más tarde del fin del turno.`,
        `Comes back ${duration(option.overShiftSeconds)} after the end of the shift.`,
      ),
    )
  }
  if (option.overWorkdaySeconds > 0) {
    problems.push(
      tr(
        `La jornada del chofer se pasa ${duration(option.overWorkdaySeconds)} del máximo.`,
        `The driver’s workday goes ${duration(option.overWorkdaySeconds)} over the maximum.`,
      ),
    )
  }
  if (option.missingSkills.length > 0) {
    problems.push(
      tr(
        `Al camión le falta: ${option.missingSkills.map((skill) => SKILLS[skill]).join(', ')}.`,
        `The truck lacks: ${option.missingSkills.map((skill) => SKILLS[skill]).join(', ')}.`,
      ),
    )
  }
  return problems
}

// "1,441 de 1,500 kg · 101 de 120 cajas": what it would carry against what it holds, per dimension
function loadOf(peak: number[], capacity: number[], dimensions: CapacityDimension[]): string {
  return dimensions
    .map((dimension, index) => {
      const carried = fromBaseUnits(peak[index] ?? 0, dimension).toLocaleString(locale, { maximumFractionDigits: 2 })
      return tr(`${carried} de ${quantity(capacity[index] ?? 0, dimension)}`, `${carried} of ${quantity(capacity[index] ?? 0, dimension)}`)
    })
    .join(' · ')
}
