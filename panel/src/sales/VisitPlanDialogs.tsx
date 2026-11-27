import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Pencil, Plus, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { sales } from '../api/endpoints'
import type { DayOfWeek, VisitFrequency, VisitPlanView } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field, Modal } from '../components/ui'
import { integer } from '../lib/format'
import { DAY_ORDER, DAYS } from '../lib/labels'
import { tr } from '../lib/i18n'
import { FREQUENCIES, slotsLabel } from './salesLabels'

export function AddAllDialog({ onClose }: { onClose: () => void }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const [frequency, setFrequency] = useState<VisitFrequency>('WEEKLY')
  const [visitsPerWeek, setVisitsPerWeek] = useState(1)
  const [minutes, setMinutes] = useState(10)
  const add = useMutation({
    mutationFn: () => sales.addAllVisitPlans(frequency, frequency === 'WEEKLY' ? visitsPerWeek : 1, minutes),
    onSuccess: (result) => {
      void queryClient.invalidateQueries({ queryKey: ['sales', 'visit-plans'] })
      toast.success(
        result.added === 0
          ? tr('Todas las tiendas ya estaban', 'Every store was already there')
          : tr(`${integer(result.added)} tiendas agregadas`, `${integer(result.added)} stores added`),
        result.added === 0
          ? undefined
          : tr('Cambia la frecuencia de cada una desde la tabla.', 'Change the frequency of each one from the table.'),
      )
      onClose()
    },
  })
  return (
    <Modal
      title={tr('Agregar tiendas a la preventa', 'Add stores to pre-sales')}
      description={tr(
        'Agrega todas las ubicaciones activas que aún no tienen frecuencia. Sus días posibles son los que reciben según su horario, o de lunes a sábado.',
        'Adds every active location that has no frequency yet. Their possible days are the ones they receive on per their hours, or Monday to Saturday.',
      )}
      icon={Plus}
      onClose={onClose}
    >
      <form
        className="form-grid"
        onSubmit={(event) => {
          event.preventDefault()
          add.mutate()
        }}
      >
        <Field label={tr('Frecuencia', 'Frequency')}>
          <select value={frequency} onChange={(event) => setFrequency(event.target.value as VisitFrequency)}>
            {Object.entries(FREQUENCIES).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        {frequency === 'WEEKLY' && (
          <Field label={tr('Visitas por semana', 'Visits per week')}>
            <input
              type="number"
              min={1}
              max={6}
              value={visitsPerWeek}
              onChange={(event) => setVisitsPerWeek(Math.min(6, Math.max(1, Number(event.target.value) || 1)))}
            />
          </Field>
        )}
        <Field label={tr('Minutos por visita', 'Minutes per visit')}>
          <input
            type="number"
            min={1}
            max={120}
            value={minutes}
            onChange={(event) => setMinutes(Math.min(120, Math.max(1, Number(event.target.value) || 1)))}
          />
        </Field>
        <div className="span-all">
          <ErrorMessage error={add.error} />
        </div>
        <div className="actions span-all">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={add.isPending}>
            {add.isPending && <ButtonSpinner />}
            {tr('Agregar', 'Add')}
          </button>
        </div>
      </form>
    </Modal>
  )
}

export function VisitPlanDialog({ plan, onClose }: { plan: VisitPlanView; onClose: () => void }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const [frequency, setFrequency] = useState<VisitFrequency>(plan.frequency)
  const [visitsPerWeek, setVisitsPerWeek] = useState(plan.visitsPerWeek)
  const [days, setDays] = useState<DayOfWeek[]>(plan.allowedDays)
  const [minutes, setMinutes] = useState(plan.visitMinutes)
  const perWeek = frequency === 'WEEKLY' ? visitsPerWeek : 1
  const tooFewDays = days.length < perWeek
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['sales', 'visit-plans'] })
  const save = useMutation({
    mutationFn: () =>
      sales.saveVisitPlan(plan.locationId, {
        frequency,
        visitsPerWeek: perWeek,
        allowedDays: days,
        visitMinutes: minutes,
      }),
    onSuccess: (saved) => {
      refresh()
      toast.success(
        tr('Frecuencia guardada', 'Frequency saved'),
        saved.repId
          ? undefined
          : tr(
              'Queda sin vendedor ni días hasta la próxima optimización del territorio.',
              'It stays without a rep or days until the next territory optimization.',
            ),
      )
      onClose()
    },
  })
  const remove = useMutation({
    mutationFn: () => sales.deleteVisitPlan(plan.locationId),
    onSuccess: () => {
      refresh()
      onClose()
    },
  })
  return (
    <Modal
      title={plan.customerName ?? tr('Tienda', 'Store')}
      description={[plan.label, plan.address].filter(Boolean).join(' · ') || undefined}
      icon={Pencil}
      onClose={onClose}
      wide
    >
      <form
        className="form-grid"
        onSubmit={(event) => {
          event.preventDefault()
          if (!tooFewDays) {
            save.mutate()
          }
        }}
      >
        <Field label={tr('Frecuencia', 'Frequency')}>
          <select value={frequency} onChange={(event) => setFrequency(event.target.value as VisitFrequency)}>
            {Object.entries(FREQUENCIES).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        {frequency === 'WEEKLY' && (
          <Field label={tr('Visitas por semana', 'Visits per week')}>
            <input
              type="number"
              min={1}
              max={6}
              value={visitsPerWeek}
              onChange={(event) => setVisitsPerWeek(Math.min(6, Math.max(1, Number(event.target.value) || 1)))}
            />
          </Field>
        )}
        <Field label={tr('Minutos por visita', 'Minutes per visit')}>
          <input
            type="number"
            min={1}
            max={120}
            value={minutes}
            onChange={(event) => setMinutes(Math.min(120, Math.max(1, Number(event.target.value) || 1)))}
          />
        </Field>
        <fieldset className="span-all checks">
          <legend>{tr('Se puede visitar', 'Can be visited')}</legend>
          {DAY_ORDER.map((day) => (
            <label key={day} className="check">
              <input
                type="checkbox"
                checked={days.includes(day)}
                onChange={(event) =>
                  setDays((current) =>
                    event.target.checked
                      ? DAY_ORDER.filter((item) => item === day || current.includes(item))
                      : current.filter((item) => item !== day),
                  )
                }
              />
              {DAYS[day]}
            </label>
          ))}
        </fieldset>
        {tooFewDays && (
          <p className="span-all field-error">
            {tr(
              `${perWeek} visitas por semana necesitan al menos ${perWeek} días para elegir.`,
              `${perWeek} visits per week need at least ${perWeek} days to choose from.`,
            )}
          </p>
        )}
        {plan.repName && (
          <p className="span-all muted">
            {tr(
              `Hoy la visita ${plan.repName}: ${slotsLabel(plan.slots, plan.frequency)}. Si los días ya no caben en lo que elijas, queda sin asignar hasta la próxima optimización.`,
              `${plan.repName} visits it today: ${slotsLabel(plan.slots, plan.frequency)}. If those days no longer fit what you choose, it stays unassigned until the next optimization.`,
            )}
          </p>
        )}
        <div className="span-all">
          <ErrorMessage error={save.error ?? remove.error} />
        </div>
        <div className="actions span-all">
          <button type="button" className="link danger" onClick={() => remove.mutate()} disabled={remove.isPending}>
            <Trash2 />
            {tr('Quitar de la preventa', 'Remove from pre-sales')}
          </button>
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={save.isPending || tooFewDays}>
            {save.isPending && <ButtonSpinner />}
            {tr('Guardar', 'Save')}
          </button>
        </div>
      </form>
    </Modal>
  )
}
