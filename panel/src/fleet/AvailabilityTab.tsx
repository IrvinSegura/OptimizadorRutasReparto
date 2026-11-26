import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Save, Truck } from 'lucide-react'
import { useEffect, useState } from 'react'
import { fleet } from '../api/endpoints'
import { useOrganization, useSession } from '../api/session'
import type { AssignmentView } from '../api/types'
import { TimeInput } from '../components/pickers'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, DateNav, EmptyState, ErrorMessage, Skeleton } from '../components/ui'
import { addDays, quantities, shortTime, today } from '../lib/format'
import { canPlan } from '../lib/labels'
import { useDrivers, useVehicles } from './use-fleet'
import { tr } from '../lib/i18n'

interface Row extends AssignmentView {
  goesOut: boolean
}

/**
 * Which vehicles go out on a day and who drives them. Until someone saves the day, it is a proposal built from the
 * drivers' shifts; a vehicle left out does not enter that day's plans.
 */
export function Availability() {
  const session = useSession()
  const queryClient = useQueryClient()
  const toast = useToast()
  const [date, setDate] = useState(addDays(today(), 1))
  const availability = useQuery({ queryKey: ['availability', date], queryFn: () => fleet.availability(date) })
  const vehicles = useVehicles()
  const drivers = useDrivers()
  const [rows, setRows] = useState<Row[]>([])
  const editable = canPlan(session.role)

  // Every active vehicle has a row; the ones the day does not list start unchecked
  useEffect(() => {
    if (!availability.data || !vehicles.data) {
      return
    }
    const listed = new Map(availability.data.assignments.map((assignment) => [assignment.vehicleId, assignment]))
    setRows(
      vehicles.data
        .filter((vehicle) => vehicle.status === 'ACTIVE')
        .map((vehicle) => {
          const assignment = listed.get(vehicle.id)
          return assignment
            ? { ...assignment, starts: shortTime(assignment.starts), ends: shortTime(assignment.ends), goesOut: true }
            : {
                vehicleId: vehicle.id,
                vehicleName: vehicle.name,
                plate: vehicle.plate,
                depotId: vehicle.depotId,
                driverId: null,
                driverName: null,
                starts: '07:00',
                ends: '16:00',
                notes: null,
                goesOut: false,
              }
        }),
    )
  }, [availability.data, vehicles.data])

  const save = useMutation({
    mutationFn: () =>
      fleet.saveAvailability(
        date,
        rows
          .filter((row) => row.goesOut)
          .map((row) => ({
            vehicleId: row.vehicleId,
            driverId: row.driverId,
            starts: row.starts,
            ends: row.ends,
            notes: row.notes,
          })),
      ),
    onSuccess: (saved) => {
      queryClient.setQueryData(['availability', date], saved)
      toast.success(
        tr('Día guardado', 'Day saved'),
        tr(`${saved.assignments.length} vehículo(s) salen el ${date}.`, `${saved.assignments.length} vehicle(s) go out on ${date}.`),
      )
    },
  })

  const update = (vehicleId: string, change: Partial<Row>) =>
    setRows((current) => current.map((row) => (row.vehicleId === vehicleId ? { ...row, ...change } : row)))

  const organization = useOrganization()
  const capacity = new Map((vehicles.data ?? []).map((vehicle) => [vehicle.id, vehicle.capacity]))

  return (
    <>
      <div className="filter-bar">
        <div className="field">
          <span className="field-label">{tr('Día', 'Day')}</span>
          <DateNav value={date} onChange={setDate} />
        </div>
        {availability.data && (
          <p className="toolbar-note row" style={{ marginBottom: 6 }}>
            {availability.data.saved ? (
              <Badge tone="success">{tr('Guardado por el equipo', 'Saved by the team')}</Badge>
            ) : (
              <>
                <Badge tone="warning">{tr('Propuesta', 'Proposal')}</Badge>
                <span className="muted">
                  {tr('Según los turnos de los choferes; todavía no se ha guardado.', 'Based on the drivers’ shifts; not saved yet.')}
                </span>
              </>
            )}
          </p>
        )}
      </div>
      <ErrorMessage error={availability.error ?? vehicles.error} />
      {!availability.data || !vehicles.data ? (
        <div className="table-card card-body stack">
          {Array.from({ length: 4 }, (_, index) => (
            <Skeleton key={index} height={30} />
          ))}
        </div>
      ) : (
        <div className="table-wrap">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">{tr('Sale', 'Goes out')}</th>
                <th scope="col">{tr('Vehículo', 'Vehicle')}</th>
                <th scope="col">{tr('Capacidad', 'Capacity')}</th>
                <th scope="col">{tr('Chofer', 'Driver')}</th>
                <th scope="col">{tr('Desde', 'From')}</th>
                <th scope="col">{tr('Hasta', 'Until')}</th>
                <th scope="col">{tr('Notas', 'Notes')}</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.vehicleId} className={row.goesOut ? undefined : 'dimmed'}>
                  <td>
                    <input
                      type="checkbox"
                      aria-label={tr(`${row.vehicleName} sale`, `${row.vehicleName} goes out`)}
                      checked={row.goesOut}
                      disabled={!editable}
                      onChange={(event) => update(row.vehicleId, { goesOut: event.target.checked })}
                    />
                  </td>
                  <td>
                    <strong>{row.vehicleName}</strong>
                    <span className="cell-sub mono">{row.plate}</span>
                  </td>
                  <td className="nowrap">
                    {quantities(capacity.get(row.vehicleId) ?? [], organization?.capacityDimensions ?? [])}
                  </td>
                  <td>
                    <select
                      value={row.driverId ?? ''}
                      disabled={!editable || !row.goesOut}
                      onChange={(event) => update(row.vehicleId, { driverId: event.target.value || null })}
                    >
                      <option value="">{tr('Sin chofer', 'No driver')}</option>
                      {(drivers.data ?? []).map((driver) => (
                        <option key={driver.id} value={driver.id}>
                          {driver.fullName}
                        </option>
                      ))}
                    </select>
                  </td>
                  <td>
                    <TimeInput
                      value={row.starts}
                      disabled={!editable || !row.goesOut}
                      placeholder="—"
                      onChange={(starts) => update(row.vehicleId, { starts })}
                    />
                  </td>
                  <td>
                    <TimeInput
                      value={row.ends}
                      disabled={!editable || !row.goesOut}
                      placeholder="—"
                      onChange={(ends) => update(row.vehicleId, { ends })}
                    />
                  </td>
                  <td>
                    <input
                      value={row.notes ?? ''}
                      maxLength={200}
                      disabled={!editable || !row.goesOut}
                      onChange={(event) => update(row.vehicleId, { notes: event.target.value || null })}
                    />
                  </td>
                </tr>
              ))}
              {rows.length === 0 && (
                <tr>
                  <td colSpan={7} className="empty-cell">
                    <EmptyState icon={Truck} title={tr('No hay vehículos activos', 'No active vehicles')} compact />
                  </td>
                </tr>
              )}
            </tbody>
          </table>
        </div>
      )}
      <ErrorMessage error={save.error} />
      {editable && (
        <div className="save-bar">
          <span>
            <strong className="num">{rows.filter((row) => row.goesOut).length}</strong>
            <span className="muted"> {tr(`de ${rows.length} vehículos salen`, `of ${rows.length} vehicles go out`)}</span>
          </span>
          <button type="button" disabled={save.isPending || rows.length === 0} onClick={() => save.mutate()}>
            {save.isPending ? <ButtonSpinner /> : <Save />}
            {tr('Guardar el día', 'Save the day')}
          </button>
        </div>
      )}
    </>
  )
}
