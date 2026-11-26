import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, Copy, Plus, Share2, Smartphone, UserPlus, UserRound } from 'lucide-react'
import { useMemo, useState } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { z } from 'zod'
import { driverDevices, fleet } from '../api/endpoints'
import { useSession } from '../api/session'
import type { DriverView, VehicleView } from '../api/types'
import { ArchiveButton } from '../components/ArchiveButton'
import { columnHelper, DataTable } from '../components/DataTable'
import { DateInput, TimeInput } from '../components/pickers'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, EmptyState, ErrorMessage, Field, Modal } from '../components/ui'
import { dateTime, shortTime, today } from '../lib/format'
import { canAdminister, canPlan, DAY_ORDER, DAYS } from '../lib/labels'
import { useDepots, useDrivers, useVehicles } from './use-fleet'
import { tr } from '../lib/i18n'

const driverHelper = columnHelper<DriverView>()

export function Drivers() {
  const session = useSession()
  const drivers = useDrivers()
  const vehicles = useVehicles()
  const [creating, setCreating] = useState(false)
  const [editing, setEditing] = useState<DriverView | null>(null)
  const [phonesOf, setPhonesOf] = useState<DriverView | null>(null)
  const admin = canAdminister(session.role)
  const vehicleNames = useMemo(
    () => new Map((vehicles.data ?? []).map((vehicle) => [vehicle.id, vehicle.name])),
    [vehicles.data],
  )
  const columns = useMemo(
    () =>
      driverHelper.columns([
        driverHelper.accessor('fullName', {
          header: tr('Nombre', 'Name'),
          cell: (info) => (
            <span className="driver-name">
              <strong>{info.getValue()}</strong>
              {info.row.original.role === 'SALES_REP' && <Badge tone="info">{tr('Vendedor', 'Sales rep')}</Badge>}
            </span>
          ),
        }),
        driverHelper.accessor('phone', { header: tr('Teléfono', 'Phone'), cell: (info) => info.getValue() ?? '—' }),
        driverHelper.accessor('licenseExpiresOn', {
          header: tr('Licencia vence', 'License expires'),
          cell: (info) =>
            info.getValue() ? (
              info.row.original.licenseExpiresSoon ? (
                <Badge tone="danger">{info.getValue()}</Badge>
              ) : (
                info.getValue()
              )
            ) : (
              '—'
            ),
        }),
        driverHelper.accessor('defaultVehicleId', {
          header: tr('Vehículo habitual', 'Usual vehicle'),
          cell: (info) => (info.getValue() ? vehicleNames.get(info.getValue()!) ?? '—' : '—'),
        }),
        driverHelper.accessor('shifts', {
          header: tr('Turnos', 'Shifts'),
          cell: (info) => {
            const shifts = info.getValue()
            const days = DAY_ORDER.filter((day) => shifts[day])
            if (days.length === 0) {
              return '—'
            }
            const first = shifts[days[0]]!
            return `${days.map((day) => DAYS[day].slice(0, 2)).join(' ')} · ${shortTime(first.starts)}–${shortTime(first.ends)}`
          },
        }),
        driverHelper.accessor('maxWorkMinutes', {
          header: tr('Jornada máx.', 'Max. workday'),
          meta: { align: 'end' },
          cell: (info) => `${Math.round(info.getValue() / 60)} h`,
        }),
        ...(canPlan(session.role)
          ? [
              driverHelper.display({
                id: 'phones',
                header: tr('App del chofer', 'Driver app'),
                cell: ({ row }) => (
                  <button
                    type="button"
                    className="secondary sm"
                    onClick={(event) => {
                      // The row itself opens the driver's details
                      event.stopPropagation()
                      setPhonesOf(row.original)
                    }}
                  >
                    <Smartphone />
                    {tr('Teléfonos', 'Phones')}
                  </button>
                ),
              }),
            ]
          : []),
      ]),
    [vehicleNames, session.role],
  )
  return (
    <>
      {canAdminister(session.role) && (
        <div className="toolbar end">
          <button type="button" onClick={() => setCreating(true)}>
            <Plus />
            {tr('Nuevo chofer', 'New driver')}
          </button>
        </div>
      )}
      <ErrorMessage error={drivers.error} />
      <DataTable
        columns={columns}
        data={drivers.data ?? []}
        loading={drivers.isPending}
        rowKey={(driver) => driver.id}
        onRowClick={admin ? setEditing : undefined}
        emptyIcon={UserRound}
        emptyTitle={tr('Aún no hay choferes', 'No drivers yet')}
        empty={tr(
          'Registra a tus choferes con sus turnos para que el plan respete su jornada.',
          'Register your drivers with their shifts so the plan respects their workday.',
        )}
      />
      {creating && <NewDriverDialog vehicles={vehicles.data ?? []} onClose={() => setCreating(false)} />}
      {editing && (
        <NewDriverDialog driver={editing} vehicles={vehicles.data ?? []} onClose={() => setEditing(null)} />
      )}
      {phonesOf && <DriverPhonesDialog driver={phonesOf} onClose={() => setPhonesOf(null)} />}
    </>
  )
}

// Where drivers open the app; the activation link carries its one-time token
const DRIVER_APP_URL = (import.meta.env.VITE_DRIVER_APP_URL as string | undefined) ?? 'http://localhost:5174'

/**
 * Links a phone to the driver with a one-time link, and revokes lost or replaced phones.
 */
function DriverPhonesDialog({ driver, onClose }: { driver: DriverView; onClose: () => void }) {
  const queryClient = useQueryClient()
  const devices = useQuery({ queryKey: ['driver-devices', driver.id], queryFn: () => driverDevices.list(driver.id) })
  const activation = useMutation({ mutationFn: () => driverDevices.activation(driver.id) })
  const revoke = useMutation({
    mutationFn: (deviceId: string) => driverDevices.revoke(driver.id, deviceId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['driver-devices', driver.id] }),
  })
  const [copied, setCopied] = useState(false)
  const link = activation.data ? `${DRIVER_APP_URL}/?token=${encodeURIComponent(activation.data.token)}` : null
  const active = (devices.data ?? []).filter((device) => !device.revokedAt)

  return (
    <Modal
      title={tr(`Teléfonos de ${driver.fullName}`, `${driver.fullName}’s phones`)}
      description={tr(
        'Con un teléfono vinculado, el chofer ve su ruta y registra entregas.',
        'With a linked phone, the driver sees their route and records deliveries.',
      )}
      icon={Smartphone}
      onClose={onClose}
    >
      <div className="stack">
        {active.length === 0 && !devices.isPending && (
          <EmptyState icon={Smartphone} compact>
            {tr('Ningún teléfono activado todavía.', 'No phone activated yet.')}
          </EmptyState>
        )}
        {active.length > 0 && (
          <ul className="issue-list">
            {active.map((device) => (
              <li key={device.id} className="card compact">
                <strong>{device.name ?? tr('Teléfono', 'Phone')}</strong>
                <small className="muted">
                  {tr('Activado', 'Activated')} {dateTime(device.activatedAt)}
                  {device.lastSeenAt && tr(` · última conexión ${dateTime(device.lastSeenAt)}`, ` · last seen ${dateTime(device.lastSeenAt)}`)}
                </small>
                <div className="actions">
                  <button
                    type="button"
                    className="link danger"
                    disabled={revoke.isPending}
                    onClick={() => revoke.mutate(device.id)}
                  >
                    {tr('Desactivar', 'Deactivate')}
                  </button>
                </div>
              </li>
            ))}
          </ul>
        )}
        <ErrorMessage error={devices.error ?? revoke.error ?? activation.error} />
        {link ? (
          <div className="stack">
            <p>
              {tr(
                `Abre este enlace en el teléfono del chofer. Sirve una sola vez y vence el ${dateTime(activation.data!.expiresAt)}.`,
                `Open this link on the driver’s phone. It works once and expires on ${dateTime(activation.data!.expiresAt)}.`,
              )}
            </p>
            <div className="device-link">{link}</div>
            <div className="actions">
              <button
                type="button"
                className="secondary"
                onClick={() => void navigator.clipboard?.writeText(link).then(() => setCopied(true))}
              >
                {copied ? <Check /> : <Copy />}
                {copied ? tr('Copiado', 'Copied') : tr('Copiar enlace', 'Copy link')}
              </button>
              {'share' in navigator && (
                <button
                  type="button"
                  className="secondary"
                  onClick={() =>
                    void navigator.share({ title: tr('Activa tu app de ruta', 'Activate your route app'), url: link }).catch(() => {})
                  }
                >
                  <Share2 />
                  {tr('Compartir', 'Share')}
                </button>
              )}
            </div>
          </div>
        ) : (
          <div className="actions">
            <button type="button" disabled={activation.isPending} onClick={() => activation.mutate()}>
              {activation.isPending ? <ButtonSpinner /> : <Smartphone />}
              {tr('Vincular un teléfono', 'Link a phone')}
            </button>
          </div>
        )}
      </div>
    </Modal>
  )
}

const driverSchema = z
  .object({
    fullName: z.string().trim().min(1, tr('Escribe el nombre.', 'Enter the name.')).max(120),
    phone: z
      .string()
      .trim()
      .min(1, tr('Escribe su teléfono.', 'Enter their phone.'))
      .max(25)
      .refine((phone) => phone.replace(/\D/g, '').length >= 10, tr('Escribe el teléfono a 10 dígitos.', 'Enter the 10-digit phone.')),
    role: z.enum(['DRIVER', 'SALES_REP']),
    licenseNumber: z.string().trim().max(30),
    licenseExpiresOn: z.string(),
    defaultVehicleId: z.string(),
    homeDepotId: z.string(),
    maxWorkHours: z.number({ error: tr('Escribe las horas.', 'Enter the hours.') }).min(1).max(16),
    days: z.array(z.string()),
    starts: z.string().min(1, tr('Elige la hora.', 'Choose the time.')),
    ends: z.string().min(1, tr('Elige la hora.', 'Choose the time.')),
  })
  .refine((driver) => driver.starts < driver.ends, {
    path: ['ends'],
    message: tr('Debe terminar después de empezar.', 'It must end after it starts.'),
  })
  // Only those who drive need a license
  .refine((driver) => driver.role === 'SALES_REP' || driver.licenseNumber.length > 0, {
    path: ['licenseNumber'],
    message: tr('Escribe el número de licencia.', 'Enter the license number.'),
  })
  .refine((driver) => driver.role === 'SALES_REP' || driver.licenseExpiresOn.length > 0, {
    path: ['licenseExpiresOn'],
    message: tr('Elige cuándo vence.', 'Choose when it expires.'),
  })
  .refine((driver) => driver.role === 'SALES_REP' || !driver.licenseExpiresOn || driver.licenseExpiresOn >= today(), {
    path: ['licenseExpiresOn'],
    message: tr('La licencia ya venció.', 'The license has expired.'),
  })

type DriverForm = z.infer<typeof driverSchema>

function NewDriverDialog({
  driver,
  vehicles,
  onClose,
}: {
  driver?: DriverView
  vehicles: VehicleView[]
  onClose: () => void
}) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const depots = useDepots()
  const workDays = driver ? DAY_ORDER.filter((day) => driver.shifts[day]) : []
  const firstShift = workDays.length > 0 ? driver?.shifts[workDays[0]] : undefined
  // The form sets one schedule for every day; a driver with different hours per day gets them evened out
  const unevenShifts = workDays.some(
    (day) => driver?.shifts[day]?.starts !== firstShift?.starts || driver?.shifts[day]?.ends !== firstShift?.ends,
  )
  const form = useForm<DriverForm>({
    resolver: zodResolver(driverSchema),
    defaultValues: driver
      ? {
          fullName: driver.fullName,
          phone: driver.phone ?? '',
          role: driver.role ?? 'DRIVER',
          licenseNumber: driver.licenseNumber ?? '',
          licenseExpiresOn: driver.licenseExpiresOn ?? '',
          defaultVehicleId: driver.defaultVehicleId ?? '',
          homeDepotId: driver.homeDepotId ?? '',
          maxWorkHours: driver.maxWorkMinutes / 60,
          days: workDays,
          starts: shortTime(firstShift?.starts) || '07:00',
          ends: shortTime(firstShift?.ends) || '16:00',
        }
      : {
          fullName: '',
          phone: '',
          role: 'DRIVER',
          licenseNumber: '',
          licenseExpiresOn: '',
          defaultVehicleId: '',
          homeDepotId: '',
          maxWorkHours: 9,
          days: ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'],
          starts: '07:00',
          ends: '16:00',
        },
  })
  const create = useMutation({
    mutationFn: (values: DriverForm) => {
      const salesRep = values.role === 'SALES_REP'
      const body = {
        fullName: values.fullName,
        phone: values.phone,
        role: values.role,
        licenseNumber: values.licenseNumber || null,
        licenseExpiresOn: values.licenseExpiresOn || null,
        // A rep takes no truck; a driver starts wherever the truck loads
        defaultVehicleId: salesRep ? null : values.defaultVehicleId || null,
        homeDepotId: salesRep ? values.homeDepotId || null : null,
        maxWorkMinutes: Math.round(values.maxWorkHours * 60),
        shifts: Object.fromEntries(values.days.map((day) => [day, { starts: values.starts, ends: values.ends }])),
      }
      return driver ? fleet.updateDriver(driver.id, body) : fleet.createDriver(body)
    },
    onSuccess: (_, values) => {
      void queryClient.invalidateQueries({ queryKey: ['drivers'] })
      void queryClient.invalidateQueries({ queryKey: ['availability'] })
      toast.success(
        values.role === 'SALES_REP' ? tr('Vendedor guardado', 'Sales rep saved') : tr('Chofer guardado', 'Driver saved'),
        driver ? undefined : tr('Vincula su teléfono desde la columna App del chofer.', 'Link their phone from the Driver app column.'),
      )
      onClose()
    },
  })
  const errors = form.formState.errors
  const salesRep = form.watch('role') === 'SALES_REP'
  return (
    <Modal
      title={driver ? tr(`Editar a ${driver.fullName}`, `Edit ${driver.fullName}`) : tr('Nuevo chofer o vendedor', 'New driver or sales rep')}
      description={
        unevenShifts
          ? tr(
              'Tiene horarios distintos según el día; al guardar quedará el mismo horario para todos los días marcados.',
              'Their hours change by day; saving sets the same hours for every ticked day.',
            )
          : salesRep
            ? tr(
                'Visita tiendas para levantar pedidos; sus turnos marcan los días y horas de sus rutas de preventa.',
                'Visits stores to take orders; their shifts set the days and hours of their presale routes.',
              )
            : tr('Sus turnos y jornada máxima limitan las rutas que se le asignan.', 'Their shifts and maximum workday limit the routes they get.')
      }
      icon={UserPlus}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={form.handleSubmit((values) => create.mutate(values))} noValidate>
        <Field label={tr('Nombre completo', 'Full name')} error={errors.fullName?.message}>
          <input {...form.register('fullName')} />
        </Field>
        <Field label={tr('Teléfono', 'Phone')} error={errors.phone?.message}>
          <input type="tel" {...form.register('phone')} />
        </Field>
        <Field label={tr('Rol', 'Role')}>
          <select {...form.register('role')}>
            <option value="DRIVER">{tr('Chofer: maneja un vehículo y entrega', 'Driver: drives a vehicle and delivers')}</option>
            <option value="SALES_REP">{tr('Vendedor: visita tiendas y levanta pedidos', 'Sales rep: visits stores and takes orders')}</option>
          </select>
        </Field>
        {salesRep ? (
          <Field label={tr('Sale del almacén', 'Leaves from the depot')}>
            <select {...form.register('homeDepotId')}>
              <option value="">{tr('Ninguno (desde su primera tienda)', 'None (from their first store)')}</option>
              {(depots.data ?? []).map((depot) => (
                <option key={depot.id} value={depot.id}>
                  {depot.name}
                </option>
              ))}
            </select>
          </Field>
        ) : (
          <>
            <Field label={tr('Número de licencia', 'License number')} error={errors.licenseNumber?.message}>
              <input {...form.register('licenseNumber')} />
            </Field>
            <Field label={tr('Licencia vence', 'License expires')} error={errors.licenseExpiresOn?.message}>
              <Controller
                control={form.control}
                name="licenseExpiresOn"
                render={({ field }) => (
                  <DateInput {...field} invalid={Boolean(errors.licenseExpiresOn)} min={today()} showRelative={false} />
                )}
              />
            </Field>
            <Field label={tr('Vehículo habitual', 'Usual vehicle')}>
              <select {...form.register('defaultVehicleId')}>
                <option value="">{tr('Ninguno', 'None')}</option>
                {vehicles.map((vehicle) => (
                  <option key={vehicle.id} value={vehicle.id}>
                    {vehicle.name}
                  </option>
                ))}
              </select>
            </Field>
          </>
        )}
        <Field label={tr('Jornada máxima (horas)', 'Maximum workday (hours)')} error={errors.maxWorkHours?.message}>
          <input type="number" min={1} max={16} step="0.5" {...form.register('maxWorkHours', { valueAsNumber: true })} />
        </Field>
        <Field label={tr('Entra', 'Starts')} error={errors.starts?.message}>
          <Controller
            control={form.control}
            name="starts"
            render={({ field }) => <TimeInput {...field} invalid={Boolean(errors.starts)} />}
          />
        </Field>
        <Field label={tr('Sale', 'Ends')} error={errors.ends?.message}>
          <Controller
            control={form.control}
            name="ends"
            render={({ field }) => <TimeInput {...field} invalid={Boolean(errors.ends)} />}
          />
        </Field>
        <fieldset className="span-all checks">
          <legend>{tr('Trabaja', 'Works')}</legend>
          {DAY_ORDER.map((day) => (
            <label key={day} className="check">
              <input type="checkbox" value={day} {...form.register('days')} />
              {DAYS[day]}
            </label>
          ))}
        </fieldset>
        <div className="span-all">
          <ErrorMessage error={create.error} />
        </div>
        <div className="actions span-all">
          {driver && (
            <ArchiveButton
              what={tr('chofer', 'driver')}
              run={() => fleet.archiveDriver(driver.id)}
              onDone={() => {
                void queryClient.invalidateQueries({ queryKey: ['drivers'] })
                onClose()
              }}
            />
          )}
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={create.isPending}>
            {create.isPending && <ButtonSpinner />}
            {salesRep ? tr('Guardar vendedor', 'Save sales rep') : tr('Guardar chofer', 'Save driver')}
          </button>
        </div>
      </form>
    </Modal>
  )
}
