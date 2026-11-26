import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Truck } from 'lucide-react'
import { useMemo, useState } from 'react'
import { useForm } from 'react-hook-form'
import { z } from 'zod'
import { fleet } from '../api/endpoints'
import { useOrganization, useSession } from '../api/session'
import type { CapacityDimension, DepotView, FuelType, VehicleSkill, VehicleView } from '../api/types'
import { ArchiveButton } from '../components/ArchiveButton'
import { columnHelper, DataTable } from '../components/DataTable'
import { Badge, ButtonSpinner, ErrorMessage, Field, Modal } from '../components/ui'
import { dimensionLabel, dimensionUnit, fromBaseUnits, integer, quantities, toBaseUnits } from '../lib/format'
import { locale, tr } from '../lib/i18n'
import { canAdminister, FUEL_TYPES, SKILLS, USUAL_FUEL, VEHICLE_TYPES } from '../lib/labels'
import { useDepots, useVehicles } from './use-fleet'

const optionalNumber = (value: unknown) => (value === '' || value === null ? undefined : Number(value))

const vehicleHelper = columnHelper<VehicleView>()

export function Vehicles() {
  const session = useSession()
  const organization = useOrganization()
  const vehicles = useVehicles()
  const depots = useDepots()
  const [creating, setCreating] = useState(false)
  const [editing, setEditing] = useState<VehicleView | null>(null)
  const admin = canAdminister(session.role)
  const dimensions = organization?.capacityDimensions ?? []
  const depotNames = useMemo(
    () => new Map((depots.data ?? []).map((depot) => [depot.id, depot.name])),
    [depots.data],
  )
  const columns = useMemo(
    () =>
      vehicleHelper.columns([
        vehicleHelper.accessor('name', { header: tr('Nombre', 'Name'), cell: (info) => <strong>{info.getValue()}</strong> }),
        vehicleHelper.accessor('plate', {
          header: tr('Placas', 'Plates'),
          cell: (info) => (info.getValue() ? <span className="mono">{info.getValue()}</span> : '—'),
        }),
        vehicleHelper.accessor('type', { header: tr('Tipo', 'Type'), cell: (info) => VEHICLE_TYPES[info.getValue()] }),
        vehicleHelper.accessor('capacity', {
          header: tr('Capacidad', 'Capacity'),
          cell: (info) => <span className="nowrap">{quantities(info.getValue(), dimensions)}</span>,
        }),
        vehicleHelper.accessor('co2GramsPerKm', {
          header: tr('Emisiones', 'Emissions'),
          cell: (info) => {
            const vehicle = info.row.original
            return (
              <span className="nowrap">
                {integer(info.getValue())} g CO₂/km
                <span className="cell-sub">
                  {FUEL_TYPES[vehicle.fuelType].label} · {vehicle.fuelPer100Km.toLocaleString(locale)} {FUEL_TYPES[vehicle.fuelType].unit}
                </span>
              </span>
            )
          },
        }),
        vehicleHelper.accessor('skills', {
          header: tr('Equipo', 'Equipment'),
          cell: (info) =>
            info.getValue().length === 0 ? (
              <span className="muted">—</span>
            ) : (
              <span className="row" style={{ flexWrap: 'wrap', gap: 4 }}>
                {info.getValue().map((skill) => (
                  <Badge key={skill} tone="info" plain>
                    {SKILLS[skill]}
                  </Badge>
                ))}
              </span>
            ),
        }),
        vehicleHelper.accessor('depotId', {
          header: tr('Almacén', 'Depot'),
          cell: (info) => {
            const loads = depotNames.get(info.getValue()) ?? '—'
            const returnId = info.row.original.returnDepotId
            return returnId ? `${loads} → ${depotNames.get(returnId) ?? '—'}` : loads
          },
        }),
        vehicleHelper.accessor('status', {
          header: tr('Estado', 'Status'),
          cell: (info) =>
            info.getValue() === 'ACTIVE' ? (
              <Badge tone="success">{tr('Activo', 'Active')}</Badge>
            ) : (
              <Badge tone="warning">{tr('En taller', 'In the shop')}</Badge>
            ),
        }),
      ]),
    [dimensions, depotNames],
  )
  return (
    <>
      {canAdminister(session.role) && (
        <div className="toolbar end">
          <button type="button" disabled={!depots.data?.length} onClick={() => setCreating(true)}>
            <Plus />
            {tr('Nuevo vehículo', 'New vehicle')}
          </button>
        </div>
      )}
      <ErrorMessage error={vehicles.error} />
      <DataTable
        columns={columns}
        data={vehicles.data ?? []}
        loading={vehicles.isPending}
        rowKey={(vehicle) => vehicle.id}
        onRowClick={admin ? setEditing : undefined}
        emptyIcon={Truck}
        emptyTitle={tr('Aún no hay vehículos', 'No vehicles yet')}
        empty={
          depots.data?.length
            ? tr('Registra tus camiones con su capacidad y equipo.', 'Register your trucks with their capacity and equipment.')
            : tr('Primero registra un almacén.', 'Register a depot first.')
        }
      />
      {creating && depots.data && (
        <NewVehicleDialog depots={depots.data} dimensions={dimensions} onClose={() => setCreating(false)} />
      )}
      {editing && depots.data && (
        <NewVehicleDialog
          vehicle={editing}
          depots={depots.data}
          dimensions={dimensions}
          onClose={() => setEditing(null)}
        />
      )}
    </>
  )
}

const vehicleSchema = z
  .object({
    name: z.string().trim().min(1, tr('Escribe el nombre.', 'Enter the name.')).max(60),
    plate: z.string().trim().min(1, tr('Escribe las placas.', 'Enter the plates.')).max(15),
    type: z.enum(['MOTORCYCLE', 'VAN', 'TRUCK_3_5T', 'TRUCK_10T']),
    capacity: z.array(
      z
        .number({ error: tr('Escribe la capacidad.', 'Enter the capacity.') })
        .positive(tr('Debe ser mayor que cero.', 'It must be greater than zero.')),
    ),
    skills: z.array(z.enum(['REFRIGERATED', 'LIFTGATE', 'SMALL_ACCESS'])),
    // Saying the truck has no special equipment is an answer too; leaving it blank is not
    plainEquipment: z.boolean(),
    depotId: z.string().min(1, tr('Elige el almacén.', 'Choose the depot.')),
    // Empty: it comes back where it loaded
    returnDepotId: z.string(),
    costPerKm: z.number().min(0).optional(),
    status: z.enum(['ACTIVE', 'MAINTENANCE']),
    fuelType: z.enum(['DIESEL', 'GASOLINE', 'LPG', 'ELECTRIC']),
    fuelPer100Km: z
      .number()
      .positive(tr('Debe ser mayor que cero.', 'It must be greater than zero.'))
      .max(200, tr('A lo más 200.', 'At most 200.'))
      .optional(),
  })
  .refine((vehicle) => vehicle.skills.length > 0 || vehicle.plainEquipment, {
    path: ['skills'],
    message: tr('Elige el equipo que trae o marca «Sin equipo especial».', 'Choose the equipment it carries or tick “No special equipment”.'),
  })
  // Only the type's usual fuel has a usual consumption to fall back on
  .refine((vehicle) => vehicle.fuelPer100Km !== undefined || vehicle.fuelType === USUAL_FUEL[vehicle.type].fuel, {
    path: ['fuelPer100Km'],
    message: tr('Escribe el consumo de este combustible.', 'Enter the consumption for this fuel.'),
  })

type VehicleForm = z.infer<typeof vehicleSchema>

function NewVehicleDialog({
  vehicle,
  depots,
  dimensions,
  onClose,
}: {
  vehicle?: VehicleView
  depots: DepotView[]
  dimensions: CapacityDimension[]
  onClose: () => void
}) {
  const queryClient = useQueryClient()
  const form = useForm<VehicleForm>({
    resolver: zodResolver(vehicleSchema),
    defaultValues: vehicle
      ? {
          name: vehicle.name,
          plate: vehicle.plate ?? '',
          type: vehicle.type,
          capacity: dimensions.map((dimension, index) => fromBaseUnits(vehicle.capacity[index] ?? 0, dimension)),
          skills: vehicle.skills,
          plainEquipment: vehicle.skills.length === 0,
          depotId: vehicle.depotId,
          returnDepotId: vehicle.returnDepotId ?? '',
          costPerKm: vehicle.costPerKmCents === null ? undefined : vehicle.costPerKmCents / 100,
          status: vehicle.status,
          fuelType: vehicle.fuelType,
          fuelPer100Km: vehicle.fuelPer100Km,
        }
      : {
          name: '',
          plate: '',
          type: 'TRUCK_3_5T',
          capacity: dimensions.map(() => 0),
          skills: [],
          plainEquipment: false,
          depotId: depots[0]?.id ?? '',
          returnDepotId: '',
          status: 'ACTIVE',
          fuelType: USUAL_FUEL.TRUCK_3_5T.fuel,
        },
  })
  const create = useMutation({
    mutationFn: (values: VehicleForm) => {
      const body = {
        name: values.name,
        plate: values.plate,
        type: values.type,
        capacity: values.capacity.map((value, index) => toBaseUnits(value, dimensions[index])),
        skills: values.skills as VehicleSkill[],
        depotId: values.depotId,
        returnDepotId: values.returnDepotId && values.returnDepotId !== values.depotId ? values.returnDepotId : null,
        fixedCostCents: vehicle?.fixedCostCents ?? null,
        costPerKmCents: values.costPerKm === undefined ? null : Math.round(values.costPerKm * 100),
        status: values.status,
        fuelType: values.fuelType,
        fuelPer100Km: values.fuelPer100Km ?? null,
      }
      return vehicle ? fleet.updateVehicle(vehicle.id, body) : fleet.createVehicle(body)
    },
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['vehicles'] })
      onClose()
    },
  })
  const errors = form.formState.errors
  const skills = form.watch('skills')
  const plainEquipment = form.watch('plainEquipment')
  const type = form.watch('type')
  const fuelType = form.watch('fuelType')
  const loadsAt = form.watch('depotId')
  const usual = USUAL_FUEL[type]
  const validate = { shouldValidate: form.formState.isSubmitted }
  return (
    <Modal
      title={vehicle ? tr(`Editar ${vehicle.name}`, `Edit ${vehicle.name}`) : tr('Nuevo vehículo', 'New vehicle')}
      description={tr('Su capacidad en cada medida de carga y el equipo que trae.', 'Its capacity in each load measure and the equipment it carries.')}
      icon={Truck}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={form.handleSubmit((values) => create.mutate(values))} noValidate>
        <Field label={tr('Nombre', 'Name')} error={errors.name?.message}>
          <input {...form.register('name')} />
        </Field>
        <Field label={tr('Placas', 'Plates')} error={errors.plate?.message}>
          <input {...form.register('plate')} />
        </Field>
        <Field label={tr('Tipo', 'Type')}>
          <select
            {...form.register('type', {
              // A new vehicle takes its type's usual fuel until someone picks one
              onChange: (event: { target: { value: keyof typeof USUAL_FUEL } }) => {
                if (!form.getFieldState('fuelType').isDirty) {
                  form.setValue('fuelType', USUAL_FUEL[event.target.value].fuel)
                }
              },
            })}
          >
            {Object.entries(VEHICLE_TYPES).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        <Field label={tr('Almacén', 'Depot')} error={errors.depotId?.message}>
          <select {...form.register('depotId')}>
            {depots.map((depot) => (
              <option key={depot.id} value={depot.id}>
                {depot.name}
              </option>
            ))}
          </select>
        </Field>
        {depots.length > 1 && (
          <Field
            label={tr('Termina el día en', 'Ends the day at')}
            hint={tr('Si duerme en otro almacén, la ruta acaba ahí.', 'If it stays overnight at another depot, the route ends there.')}
          >
            <select {...form.register('returnDepotId')}>
              <option value="">{tr('El mismo almacén', 'The same depot')}</option>
              {depots
                .filter((depot) => depot.id !== loadsAt)
                .map((depot) => (
                  <option key={depot.id} value={depot.id}>
                    {depot.name}
                  </option>
                ))}
            </select>
          </Field>
        )}
        {dimensions.map((dimension, index) => (
          <Field
            key={dimension}
            label={`${dimensionLabel(dimension)} (${dimensionUnit(dimension)})`}
            error={errors.capacity?.[index]?.message}
          >
            <input type="number" min={0} step="any" {...form.register(`capacity.${index}`, { setValueAs: optionalNumber })} />
          </Field>
        ))}
        <Field
          label={tr('Costo por km (opcional)', 'Cost per km (optional)')}
          error={errors.costPerKm?.message}
          hint={tr('Vacío: el de la organización.', 'Empty: the organization’s.')}
        >
          <input type="number" min={0} step="0.01" {...form.register('costPerKm', { setValueAs: optionalNumber })} />
        </Field>
        <Field label={tr('Combustible', 'Fuel')}>
          <select {...form.register('fuelType')}>
            {(Object.entries(FUEL_TYPES) as [FuelType, { label: string }][]).map(([value, { label }]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        <Field
          label={tr(`Consumo (${FUEL_TYPES[fuelType].unit})`, `Consumption (${FUEL_TYPES[fuelType].unit})`)}
          error={errors.fuelPer100Km?.message}
          hint={
            fuelType === usual.fuel
              ? tr(
                  `Vacío: ${usual.per100Km.toLocaleString(locale)}, lo usual para su tipo. Se usa para estimar el CO₂.`,
                  `Empty: ${usual.per100Km.toLocaleString(locale)}, the usual for its type. It is used to estimate CO₂.`,
                )
              : tr('Se usa para estimar el CO₂ de sus rutas.', 'It is used to estimate the CO₂ of its routes.')
          }
        >
          <input
            type="number"
            min={0}
            max={200}
            step="0.1"
            placeholder={fuelType === usual.fuel ? usual.per100Km.toLocaleString(locale) : undefined}
            {...form.register('fuelPer100Km', { setValueAs: optionalNumber })}
          />
        </Field>
        {vehicle && (
          <Field
            label={tr('Estado', 'Status')}
            hint={tr('En taller no entra a los planes hasta que vuelva a estar activo.', 'In the shop it stays out of plans until it is active again.')}
          >
            <select {...form.register('status')}>
              <option value="ACTIVE">{tr('Activo', 'Active')}</option>
              <option value="MAINTENANCE">{tr('En taller', 'In the shop')}</option>
            </select>
          </Field>
        )}
        <fieldset className="span-all checks" aria-invalid={Boolean(errors.skills)}>
          <legend>{tr('Equipo', 'Equipment')}</legend>
          {(Object.entries(SKILLS) as [VehicleSkill, string][]).map(([value, label]) => (
            <label key={value} className="check">
              <input
                type="checkbox"
                checked={skills.includes(value)}
                onChange={(event) => {
                  const next = event.target.checked ? [...skills, value] : skills.filter((skill) => skill !== value)
                  form.setValue('skills', next, validate)
                  if (event.target.checked) {
                    form.setValue('plainEquipment', false, validate)
                  }
                }}
              />
              {label}
            </label>
          ))}
          <label className="check">
            <input
              type="checkbox"
              checked={plainEquipment}
              onChange={(event) => {
                form.setValue('plainEquipment', event.target.checked, validate)
                if (event.target.checked) {
                  form.setValue('skills', [], validate)
                }
              }}
            />
            {tr('Sin equipo especial', 'No special equipment')}
          </label>
          {errors.skills && (
            <p className="field-error span-all" role="alert">
              {errors.skills.message}
            </p>
          )}
        </fieldset>
        <div className="span-all">
          <ErrorMessage error={create.error} />
        </div>
        <div className="actions span-all">
          {vehicle && (
            <ArchiveButton
              what={tr('vehículo', 'vehicle')}
              run={() => fleet.archiveVehicle(vehicle.id)}
              onDone={() => {
                void queryClient.invalidateQueries({ queryKey: ['vehicles'] })
                onClose()
              }}
            />
          )}
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={create.isPending}>
            {create.isPending && <ButtonSpinner />}
            {tr('Guardar vehículo', 'Save vehicle')}
          </button>
        </div>
      </form>
    </Modal>
  )
}
