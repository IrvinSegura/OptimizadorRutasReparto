import { zodResolver } from '@hookform/resolvers/zod'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Archive, CircleCheck, FileUp, List, MapPin, MapPinned, Plus, Search, Store, UserPlus } from 'lucide-react'
import { Marker } from 'maplibre-gl'
import { useEffect, useRef, useState } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { useSearchParams } from 'react-router'
import { z } from 'zod'
import { customers } from '../api/endpoints'
import { useSession } from '../api/session'
import type { CustomerSummary, OrderView, ReviewItem } from '../api/types'
import { ArchivedList } from '../components/ArchivedList'
import { columnHelper, DataTable } from '../components/DataTable'
import { ImportDialog } from '../components/ImportDialog'
import { TimeInput } from '../components/pickers'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, EmptyState, ErrorMessage, Field, Modal, PageHeader, Pager, Spinner } from '../components/ui'
import { useMap } from '../lib/use-map'
import { canPlan, GEOCODE_STATUS } from '../lib/labels'
import { CustomerDetail } from './CustomerDetail'
import { OrderDetail } from '../orders/OrderDetail'
import { tr } from '../lib/i18n'
import './customers.css'

const PAGE_SIZE = 50
const helper = columnHelper<CustomerSummary>()

const COLUMNS = helper.columns([
  helper.accessor('code', { header: tr('Código', 'Code'), cell: (info) => <span className="mono">{info.getValue()}</span> }),
  helper.accessor('name', { header: tr('Nombre', 'Name'), cell: (info) => <strong>{info.getValue()}</strong> }),
  helper.accessor('phone', { header: tr('Teléfono', 'Phone'), cell: (info) => info.getValue() ?? '—' }),
  helper.display({
    id: 'address',
    header: tr('Dirección principal', 'Main address'),
    cell: ({ row }) => (
      <span className="clip">
        {row.original.mainLocation?.formattedAddress ?? row.original.mainLocation?.addressLine ?? '—'}
      </span>
    ),
  }),
  helper.display({
    id: 'geocode',
    header: tr('Ubicación', 'Location'),
    cell: ({ row }) => {
      const status = row.original.mainLocation?.geocodeStatus
      return status ? (
        <Badge tone={status === 'CONFIRMED' ? 'success' : 'warning'}>{GEOCODE_STATUS[status] ?? status}</Badge>
      ) : (
        '—'
      )
    },
  }),
])

export function CustomersPage() {
  const session = useSession()
  const [params, setParams] = useSearchParams()
  const view = params.get('vista')
  const tab = view === 'revisar' ? 'review' : view === 'archivados' ? 'archived' : 'list'
  const editable = canPlan(session.role)
  const [dialog, setDialog] = useState<'new' | 'import' | null>(null)
  const queryClient = useQueryClient()
  const toast = useToast()

  const review = useQuery({ queryKey: ['review'], queryFn: () => customers.review(200), enabled: editable })

  return (
    <section className="page">
      <PageHeader
        title={tr('Clientes', 'Customers')}
        description={tr(
          'Las tiendas que surtes: dónde están, a qué hora reciben y qué necesitan para atenderlas.',
          'The stores you supply: where they are, when they receive and what they need to be served.',
        )}
        actions={
          editable && (
            <>
              <button type="button" className="secondary" onClick={() => setDialog('import')}>
                <FileUp />
                {tr('Importar archivo', 'Import file')}
              </button>
              <button type="button" onClick={() => setDialog('new')}>
                <Plus />
                {tr('Nuevo cliente', 'New customer')}
              </button>
            </>
          )
        }
      />
      <div className="tabs" role="tablist">
        <button type="button" role="tab" aria-selected={tab === 'list'} onClick={() => setParams({})}>
          <List />
          {tr('Catálogo', 'Catalog')}
        </button>
        {editable && (
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'review'}
            onClick={() => setParams({ vista: 'revisar' })}
          >
            <MapPinned />
            {tr('Por ubicar en el mapa', 'To locate on the map')}{' '}
            {review.data && review.data.total > 0 && <Badge tone="warning">{review.data.total}</Badge>}
          </button>
        )}
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'archived'}
          onClick={() => setParams({ vista: 'archivados' })}
        >
          <Archive />
          {tr('Archivados', 'Archived')}
        </button>
      </div>
      {tab === 'list' && <CustomerList />}
      {tab === 'review' && <ReviewQueue items={review.data?.items} error={review.error} />}
      {tab === 'archived' && <ArchivedCustomers canRestore={editable} />}

      {dialog === 'import' && (
        <ImportDialog
          title={tr('Importar clientes', 'Import customers')}
          help={
            <p>
              {tr('Una fila por cliente con', 'One row per customer with')} <code>codigo</code>, <code>nombre</code> {tr('y', 'and')}{' '}
              <code>direccion</code>. {tr('Opcionales:', 'Optional:')} <code>colonia</code>, <code>cp</code>, <code>ciudad</code>,{' '}
              <code>estado</code>, <code>latitud</code>, <code>longitud</code>, <code>telefono</code>, <code>minutos_servicio</code>,{' '}
              <code>ventanas</code> (08:00-12:00 14:00-18:00), <code>dias</code> {tr('y', 'and')} <code>requisitos</code>.{' '}
              {tr(
                'Si un código ya existe, se actualiza. Las direcciones sin coordenadas se buscan en el mapa y las imprecisas quedan por revisar.',
                'If a code already exists, it is updated. Addresses without coordinates are looked up on the map and imprecise ones are left to review.',
              )}
            </p>
          }
          run={customers.import}
          onClose={() => setDialog(null)}
          onApplied={() => {
            void queryClient.invalidateQueries({ queryKey: ['customers'] })
            void queryClient.invalidateQueries({ queryKey: ['review'] })
          }}
        />
      )}
      {dialog === 'new' && (
        <NewCustomerDialog
          onClose={() => setDialog(null)}
          onCreated={() => {
            setDialog(null)
            toast.success(
              tr('Cliente guardado', 'Customer saved'),
              tr('Si no tenía coordenadas, se busca su dirección en el mapa.', 'If it had no coordinates, its address is looked up on the map.'),
            )
            void queryClient.invalidateQueries({ queryKey: ['customers'] })
            void queryClient.invalidateQueries({ queryKey: ['review'] })
          }}
        />
      )}
    </section>
  )
}

function CustomerList() {
  const [search, setSearch] = useState('')
  const [q, setQ] = useState('')
  const [page, setPage] = useState(0)
  const [openCustomer, setOpenCustomer] = useState<string | null>(null)
  const [openOrder, setOpenOrder] = useState<OrderView | null>(null)

  // Search as the person types, without a request per keystroke
  useEffect(() => {
    const timer = setTimeout(() => {
      setQ(search.trim())
      setPage(0)
    }, 300)
    return () => clearTimeout(timer)
  }, [search])

  const query = useQuery({
    queryKey: ['customers', q, page],
    queryFn: () => customers.search(q, page, PAGE_SIZE),
    placeholderData: keepPreviousData,
  })
  return (
    <>
      <div className="filter-bar">
        <div className="grow">
          <Field label={tr('Buscar', 'Search')}>
            <span className="input-icon">
              <Search />
              <input
                type="search"
                placeholder={tr('Código, nombre o teléfono', 'Code, name or phone')}
                value={search}
                onChange={(event) => setSearch(event.target.value)}
              />
            </span>
          </Field>
        </div>
      </div>
      <ErrorMessage error={query.error} />
      <DataTable
        columns={COLUMNS}
        data={query.data?.items ?? []}
        loading={query.isPending}
        rowKey={(customer) => customer.id}
        onRowClick={(customer) => setOpenCustomer(customer.id)}
        emptyIcon={Store}
        emptyTitle={q ? tr('Ningún cliente coincide', 'No customer matches') : tr('Aún no hay clientes', 'No customers yet')}
        empty={
          q
            ? tr(`No encontramos «${q}» en código, nombre ni teléfono.`, `We did not find “${q}” in code, name or phone.`)
            : tr('Captura uno o importa tu catálogo desde un archivo.', 'Enter one or import your catalog from a file.')
        }
        footer={
          query.data &&
          query.data.total > 0 && <Pager page={page} size={PAGE_SIZE} total={query.data.total} onPage={setPage} />
        }
      />
      {openCustomer && (
        <CustomerDetail customerId={openCustomer} onClose={() => setOpenCustomer(null)} onOrder={setOpenOrder} />
      )}
      {openOrder && <OrderDetail order={openOrder} onClose={() => setOpenOrder(null)} />}
    </>
  )
}

/**
 * Locations whose point is missing or doubtful: pick one, click where it really is, and save.
 */
function ReviewQueue({ items, error }: { items: ReviewItem[] | undefined; error: unknown }) {
  const queryClient = useQueryClient()
  const container = useRef<HTMLDivElement>(null)
  const map = useMap(container)
  const marker = useRef<Marker | null>(null)
  const [selected, setSelected] = useState<ReviewItem | null>(null)
  const [point, setPoint] = useState<{ latitude: number; longitude: number } | null>(null)

  const save = useMutation({
    mutationFn: () => customers.placeOnMap(selected!.location.id, point!.latitude, point!.longitude),
    onSuccess: () => {
      setSelected(null)
      setPoint(null)
      void queryClient.invalidateQueries({ queryKey: ['review'] })
      void queryClient.invalidateQueries({ queryKey: ['customers'] })
    },
  })

  // A click on the map moves the pin of the selected location
  useEffect(() => {
    if (!map) {
      return
    }
    const onClick = (event: { lngLat: { lat: number; lng: number } }) => {
      if (selected) {
        setPoint({ latitude: event.lngLat.lat, longitude: event.lngLat.lng })
      }
    }
    map.on('click', onClick)
    return () => {
      map.off('click', onClick)
    }
  }, [map, selected])

  useEffect(() => {
    if (!map) {
      return
    }
    marker.current?.remove()
    marker.current = null
    if (point) {
      const pin = new Marker({ color: '#d1242f', draggable: true }).setLngLat([point.longitude, point.latitude]).addTo(map)
      pin.on('dragend', () => {
        const at = pin.getLngLat()
        setPoint({ latitude: at.lat, longitude: at.lng })
      })
      marker.current = pin
    }
  }, [map, point])

  const choose = (item: ReviewItem) => {
    setSelected(item)
    save.reset()
    const { latitude, longitude } = item.location
    if (latitude !== null && longitude !== null) {
      setPoint({ latitude, longitude })
      map?.flyTo({ center: [longitude, latitude], zoom: 16 })
    } else {
      setPoint(null)
    }
  }

  return (
    <div className="split">
      <aside className="split-list">
        <ErrorMessage error={error} />
        {items === undefined ? (
          <Spinner />
        ) : items.length === 0 ? (
          <EmptyState icon={CircleCheck} tone="success" title={tr('Todo ubicado', 'Everything located')} compact>
            {tr('Todas las ubicaciones están confirmadas.', 'All locations are confirmed.')}
          </EmptyState>
        ) : (
          <ul className="pick-list">
            {items.map((item) => (
              <li key={item.location.id}>
                <button
                  type="button"
                  className={selected?.location.id === item.location.id ? 'selected' : undefined}
                  onClick={() => choose(item)}
                >
                  <strong>
                    {item.customerCode} · {item.customerName}
                  </strong>
                  <span>{item.location.formattedAddress ?? item.location.addressLine}</span>
                  <small className="muted">
                    {item.location.latitude === null
                      ? tr('Sin punto', 'No point')
                      : tr(
                          `Confianza ${Math.round((item.location.geocodeConfidence ?? 0) * 100)} %`,
                          `Confidence ${Math.round((item.location.geocodeConfidence ?? 0) * 100)} %`,
                        )}
                  </small>
                </button>
              </li>
            ))}
          </ul>
        )}
      </aside>
      <div className="split-map">
        <div ref={container} className="map" />
        {!selected && items && items.length > 0 && (
          <div className="map-panel">
            <p className="row">
              <MapPin size={16} className="muted" />
              <span>{tr('Elige un cliente de la lista y haz clic en el mapa donde está.', 'Pick a customer from the list and click on the map where it is.')}</span>
            </p>
          </div>
        )}
        {selected && (
          <div className="map-panel">
            <p>
              <strong>{selected.customerName}</strong>
              <br />
              <span className="muted">
                {selected.location.addressLine}
                {selected.location.city ? `, ${selected.location.city}` : ''}
              </span>
            </p>
            <p className="muted">
              {point
                ? tr(
                    `Punto: ${point.latitude.toFixed(6)}, ${point.longitude.toFixed(6)}. Arrastra el pin o haz clic en otro lugar.`,
                    `Point: ${point.latitude.toFixed(6)}, ${point.longitude.toFixed(6)}. Drag the pin or click somewhere else.`,
                  )
                : tr('Haz clic en el mapa donde está el cliente.', 'Click on the map where the customer is.')}
            </p>
            <ErrorMessage error={save.error} />
            <button type="button" disabled={!point || save.isPending} onClick={() => save.mutate()}>
              {save.isPending ? <ButtonSpinner /> : <CircleCheck />}
              {tr('Confirmar ubicación', 'Confirm location')}
            </button>
          </div>
        )}
      </div>
    </div>
  )
}

const optionalNumber = (value: unknown) => (value === '' || value === null ? undefined : Number(value))

const customerSchema = z.object({
  code: z.string().trim().min(1, tr('Escribe el código.', 'Enter the code.')).max(40),
  name: z.string().trim().min(1, tr('Escribe el nombre.', 'Enter the name.')).max(120),
  phone: z.string().trim().max(25),
  addressLine: z.string().trim().min(1, tr('Escribe la calle y el número.', 'Enter the street and number.')).max(200),
  neighborhood: z.string().trim().max(120),
  postalCode: z.string().trim().max(10),
  city: z.string().trim().max(120),
  state: z.string().trim().max(80),
  latitude: z.number().min(-90).max(90).optional(),
  longitude: z.number().min(-180).max(180).optional(),
  serviceMinutes: z.number().int().min(1).max(240).optional(),
  opens: z.string(),
  closes: z.string(),
})

type CustomerForm = z.infer<typeof customerSchema>

const ALL_DAYS = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'] as const

function NewCustomerDialog({ onClose, onCreated }: { onClose: () => void; onCreated: () => void }) {
  const form = useForm<CustomerForm>({
    resolver: zodResolver(customerSchema),
    defaultValues: {
      code: '',
      name: '',
      phone: '',
      addressLine: '',
      neighborhood: '',
      postalCode: '',
      city: '',
      state: '',
      opens: '',
      closes: '',
    },
  })
  const create = useMutation({
    mutationFn: (values: CustomerForm) =>
      customers.create({
        customer: { code: values.code, name: values.name, phone: values.phone || null },
        location: {
          addressLine: values.addressLine,
          neighborhood: values.neighborhood || null,
          postalCode: values.postalCode || null,
          city: values.city || null,
          state: values.state || null,
          latitude: values.latitude ?? null,
          longitude: values.longitude ?? null,
          serviceMinutes: values.serviceMinutes ?? null,
          windows:
            values.opens && values.closes
              ? Object.fromEntries(ALL_DAYS.map((day) => [day, [{ opens: values.opens, closes: values.closes }]]))
              : undefined,
        },
      }),
    onSuccess: onCreated,
  })
  const errors = form.formState.errors
  return (
    <Modal
      title={tr('Nuevo cliente', 'New customer')}
      description={tr(
        'Con su dirección principal; después puedes ajustar el punto en el mapa.',
        'With its main address; you can adjust the point on the map later.',
      )}
      icon={UserPlus}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={form.handleSubmit((values) => create.mutate(values))} noValidate>
        <div className="form-section">{tr('Cliente', 'Customer')}</div>
        <Field label={tr('Código', 'Code')} error={errors.code?.message}>
          <input {...form.register('code')} />
        </Field>
        <Field label={tr('Nombre', 'Name')} error={errors.name?.message}>
          <input {...form.register('name')} />
        </Field>
        <Field label={tr('Teléfono', 'Phone')} error={errors.phone?.message}>
          <input type="tel" {...form.register('phone')} />
        </Field>
        <div className="form-section">{tr('Dirección', 'Address')}</div>
        <Field label={tr('Calle y número', 'Street and number')} error={errors.addressLine?.message}>
          <input {...form.register('addressLine')} />
        </Field>
        <Field label={tr('Colonia', 'Neighborhood')}>
          <input {...form.register('neighborhood')} />
        </Field>
        <Field label={tr('Código postal', 'Postal code')}>
          <input inputMode="numeric" {...form.register('postalCode')} />
        </Field>
        <Field label={tr('Ciudad', 'City')}>
          <input {...form.register('city')} />
        </Field>
        <Field label={tr('Estado', 'State')}>
          <input {...form.register('state')} />
        </Field>
        <Field
          label={tr('Latitud', 'Latitude')}
          error={errors.latitude?.message}
          hint={tr('Vacío: se busca la dirección.', 'Empty: the address is looked up.')}
        >
          <input type="number" step="any" {...form.register('latitude', { setValueAs: optionalNumber })} />
        </Field>
        <Field label={tr('Longitud', 'Longitude')} error={errors.longitude?.message}>
          <input type="number" step="any" {...form.register('longitude', { setValueAs: optionalNumber })} />
        </Field>
        <div className="form-section">{tr('Servicio', 'Service')}</div>
        <Field label={tr('Minutos de servicio', 'Service minutes')} error={errors.serviceMinutes?.message}>
          <input type="number" min={1} max={240} {...form.register('serviceMinutes', { setValueAs: optionalNumber })} />
        </Field>
        <Field label={tr('Recibe de', 'Receives from')} hint={tr('Todos los días; vacío: a cualquier hora.', 'Every day; empty: any time.')}>
          <Controller
            control={form.control}
            name="opens"
            render={({ field }) => (
              <TimeInput {...field} invalid={Boolean(errors.opens)} placeholder={tr('A cualquier hora', 'Any time')} />
            )}
          />
        </Field>
        <Field label={tr('Recibe hasta', 'Receives until')}>
          <Controller
            control={form.control}
            name="closes"
            render={({ field }) => (
              <TimeInput {...field} invalid={Boolean(errors.closes)} placeholder={tr('A cualquier hora', 'Any time')} />
            )}
          />
        </Field>
        <div className="span-all">
          <ErrorMessage error={create.error} />
        </div>
        <div className="actions span-all">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={create.isPending}>
            {create.isPending && <ButtonSpinner />}
            {tr('Guardar cliente', 'Save customer')}
          </button>
        </div>
      </form>
    </Modal>
  )
}

/** Archived customers, to bring back with their places. */
function ArchivedCustomers({ canRestore }: { canRestore: boolean }) {
  const queryClient = useQueryClient()
  const archived = useQuery({ queryKey: ['customers-archived'], queryFn: customers.archived })
  return (
    <ArchivedList
      loading={archived.isPending}
      error={archived.error}
      canRestore={canRestore}
      emptyText={tr(
        'Los clientes que archives aparecen aquí para restaurarlos con sus direcciones.',
        'The customers you archive show here so you can restore them with their addresses.',
      )}
      onRestored={() => {
        void queryClient.invalidateQueries({ queryKey: ['customers-archived'] })
        void queryClient.invalidateQueries({ queryKey: ['customers'] })
      }}
      rows={archived.data?.map((customer) => ({
        key: customer.id,
        icon: Store,
        title: customer.name,
        detail: customer.code,
        archivedAt: customer.archivedAt,
        blocker: customer.codeTaken ? tr('otro cliente activo tiene su código', 'another active customer has its code') : null,
        restore: () => customers.restore(customer.id),
      }))}
    />
  )
}
