import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Warehouse } from 'lucide-react'
import { useState } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { z } from 'zod'
import { fleet } from '../api/endpoints'
import { useSession } from '../api/session'
import type { DepotView } from '../api/types'
import { ArchiveButton } from '../components/ArchiveButton'
import { columnHelper, DataTable } from '../components/DataTable'
import { addressText, LocationPicker } from '../components/LocationPicker'
import { TimeInput } from '../components/pickers'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field, Modal } from '../components/ui'
import { shortTime } from '../lib/format'
import { canAdminister } from '../lib/labels'
import { useDepots } from './use-fleet'
import { tr } from '../lib/i18n'

const depotHelper = columnHelper<DepotView>()

const DEPOT_COLUMNS = depotHelper.columns([
  depotHelper.accessor('name', { header: tr('Nombre', 'Name'), cell: (info) => <strong>{info.getValue()}</strong> }),
  depotHelper.accessor('address', { header: tr('Dirección', 'Address'), cell: (info) => info.getValue() ?? '—' }),
  depotHelper.display({
    id: 'loading',
    header: tr('Carga', 'Loading'),
    cell: ({ row }) => `${shortTime(row.original.loadingOpens)}–${shortTime(row.original.loadingCloses)}`,
  }),
  depotHelper.display({
    id: 'point',
    header: tr('Coordenadas', 'Coordinates'),
    cell: ({ row }) => (
      <span className="mono muted">
        {row.original.latitude.toFixed(5)}, {row.original.longitude.toFixed(5)}
      </span>
    ),
  }),
])

export function Depots() {
  const session = useSession()
  const depots = useDepots()
  const [creating, setCreating] = useState(false)
  const [editing, setEditing] = useState<DepotView | null>(null)
  const admin = canAdminister(session.role)
  return (
    <>
      {canAdminister(session.role) && (
        <div className="toolbar end">
          <button type="button" onClick={() => setCreating(true)}>
            <Plus />
            {tr('Nuevo almacén', 'New depot')}
          </button>
        </div>
      )}
      <ErrorMessage error={depots.error} />
      <DataTable
        columns={DEPOT_COLUMNS}
        data={depots.data ?? []}
        loading={depots.isPending}
        rowKey={(depot) => depot.id}
        onRowClick={admin ? setEditing : undefined}
        emptyIcon={Warehouse}
        emptyTitle={tr('Aún no hay almacenes', 'No depots yet')}
        empty={tr(
          'Los vehículos salen de un almacén y vuelven a él; registra al menos uno.',
          'Vehicles leave from a depot and come back to it; register at least one.',
        )}
      />
      {creating && <NewDepotDialog onClose={() => setCreating(false)} />}
      {editing && <NewDepotDialog depot={editing} onClose={() => setEditing(null)} />}
    </>
  )
}

const depotSchema = z
  .object({
    name: z.string().trim().min(1, tr('Escribe el nombre.', 'Enter the name.')).max(80),
    address: z.string().trim().max(200),
    latitude: z.number({ error: tr('Marca el almacén en el mapa.', 'Mark the depot on the map.') }).min(-90).max(90),
    longitude: z.number({ error: tr('Marca el almacén en el mapa.', 'Mark the depot on the map.') }).min(-180).max(180),
    loadingOpens: z.string().min(1, tr('Elige la hora.', 'Choose the time.')),
    loadingCloses: z.string().min(1, tr('Elige la hora.', 'Choose the time.')),
  })
  .refine((depot) => depot.loadingOpens < depot.loadingCloses, {
    path: ['loadingCloses'],
    message: tr('Debe cerrar después de abrir.', 'It must close after it opens.'),
  })

function NewDepotDialog({ depot, onClose }: { depot?: DepotView; onClose: () => void }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const form = useForm<z.input<typeof depotSchema>, unknown, z.infer<typeof depotSchema>>({
    resolver: zodResolver(depotSchema),
    defaultValues: depot
      ? {
          name: depot.name,
          address: depot.address ?? '',
          latitude: depot.latitude,
          longitude: depot.longitude,
          loadingOpens: shortTime(depot.loadingOpens) || '05:00',
          loadingCloses: shortTime(depot.loadingCloses) || '09:00',
        }
      : { name: '', address: '', loadingOpens: '05:00', loadingCloses: '09:00' },
  })
  const create = useMutation({
    mutationFn: (values: z.infer<typeof depotSchema>) =>
      depot ? fleet.updateDepot(depot.id, values) : fleet.createDepot(values),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['depots'] })
      toast.success(tr('Almacén guardado', 'Depot saved'))
      onClose()
    },
  })
  const errors = form.formState.errors
  const [latitude, longitude, address] = form.watch(['latitude', 'longitude', 'address'])
  const point = latitude !== undefined && longitude !== undefined ? { latitude, longitude } : null
  return (
    <Modal
      title={depot ? tr(`Editar ${depot.name}`, `Edit ${depot.name}`) : tr('Nuevo almacén', 'New depot')}
      description={tr(
        'De aquí salen y aquí vuelven los vehículos. Márcalo en el mapa: las coordenadas se toman de ahí.',
        'Vehicles leave from here and come back here. Mark it on the map: the coordinates are taken from there.',
      )}
      icon={Warehouse}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={form.handleSubmit((values) => create.mutate(values))} noValidate>
        <Field label={tr('Nombre', 'Name')} error={errors.name?.message}>
          <input {...form.register('name')} />
        </Field>
        <Field label={tr('Carga desde', 'Loading from')} error={errors.loadingOpens?.message}>
          <Controller
            control={form.control}
            name="loadingOpens"
            render={({ field }) => <TimeInput {...field} invalid={Boolean(errors.loadingOpens)} />}
          />
        </Field>
        <Field label={tr('Carga hasta', 'Loading until')} error={errors.loadingCloses?.message}>
          <Controller
            control={form.control}
            name="loadingCloses"
            render={({ field }) => <TimeInput {...field} invalid={Boolean(errors.loadingCloses)} />}
          />
        </Field>
        <Field
          label={tr('Dirección', 'Address')}
          error={errors.address?.message}
          hint={tr(
            'Se llena al marcar el mapa; corrígela si hace falta. También puedes escribirla y usar «Ubicar dirección».',
            'It fills in when you mark the map; fix it if needed. You can also type it and use “Locate address”.',
          )}
          className="span-all"
        >
          <input {...form.register('address')} />
        </Field>
        <div className="span-all">
          <LocationPicker
            value={point}
            address={address}
            height={260}
            onChange={(next, formattedAddress) => {
              form.setValue('latitude', next.latitude, { shouldValidate: form.formState.isSubmitted })
              form.setValue('longitude', next.longitude, { shouldValidate: form.formState.isSubmitted })
              if (formattedAddress && !form.getValues('address').trim()) {
                form.setValue('address', formattedAddress.slice(0, 200))
              }
            }}
            onAddress={(found) =>
              form.setValue('address', addressText(found).slice(0, 200), { shouldValidate: form.formState.isSubmitted })
            }
          />
          {(errors.latitude || errors.longitude) && (
            <p className="field-error" role="alert">
              {errors.latitude?.message ?? errors.longitude?.message}
            </p>
          )}
        </div>
        <div className="span-all">
          <ErrorMessage error={create.error} />
        </div>
        <div className="actions span-all">
          {depot && (
            <ArchiveButton
              what={tr('almacén', 'depot')}
              run={() => fleet.archiveDepot(depot.id)}
              onDone={() => {
                void queryClient.invalidateQueries({ queryKey: ['depots'] })
                onClose()
              }}
            />
          )}
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={create.isPending}>
            {create.isPending && <ButtonSpinner />}
            {tr('Guardar almacén', 'Save depot')}
          </button>
        </div>
      </form>
    </Modal>
  )
}
