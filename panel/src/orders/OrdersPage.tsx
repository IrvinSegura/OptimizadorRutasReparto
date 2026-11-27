import { zodResolver } from '@hookform/resolvers/zod'
import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { CalendarClock, CalendarSync, FileUp, MapPinPlus, Package, PackagePlus, Plus, Search, XCircle } from 'lucide-react'
import { useEffect, useMemo, useState } from 'react'
import { Controller, useForm } from 'react-hook-form'
import { useSearchParams } from 'react-router'
import { z } from 'zod'
import { orders } from '../api/endpoints'
import { useOrganization, useSession } from '../api/session'
import type { CapacityDimension, OrderStatus, OrderView } from '../api/types'
import { AddToRouteDialog } from './AddToRouteDialog'
import { ChipFilter } from '../components/ChipFilter'
import { CustomerInput } from './CustomerInput'
import { columnHelper, DataTable } from '../components/DataTable'
import { ImportDialog } from '../components/ImportDialog'
import { DateInput, TimeInput } from '../components/pickers'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, DateNav, ErrorMessage, Field, Modal, PageHeader, Pager } from '../components/ui'
import {
  addDays,
  dimensionLabel,
  longDate,
  dimensionUnit,
  shortDate,
  money,
  quantities,
  shortTime,
  today,
  toBaseUnits,
} from '../lib/format'
import {
  canCancelOrder,
  canPlan,
  canRescheduleOrder,
  ORDER_KIND,
  ORDER_STATUS,
  ORDER_TONE,
  PRIORITY,
} from '../lib/labels'
import { OrderDetail } from './OrderDetail'
import { tr } from '../lib/i18n'

const PAGE_SIZE = 100

const helper = columnHelper<OrderView>()

export function OrdersPage() {
  const session = useSession()
  const organization = useOrganization()
  const queryClient = useQueryClient()
  const toast = useToast()
  const [params, setParams] = useSearchParams()
  const date = params.get('fecha') ?? addDays(today(), 1)
  const status = (params.get('estado') ?? '') as OrderStatus | ''
  const page = Number(params.get('pagina') ?? 0)
  const q = params.get('buscar') ?? ''
  // A folio is often looked up without knowing its day
  const allDays = !!q && params.get('dias') === 'todos'
  const [search, setSearch] = useState(q)
  const [dialog, setDialog] = useState<
    { kind: 'new' } | { kind: 'import' } | { kind: 'cancel' | 'reschedule' | 'detail' | 'add-to-route'; order: OrderView } | null
  >(null)

  const query = useQuery({
    queryKey: ['orders', allDays ? null : date, status, q, page],
    queryFn: () => orders.search({ date: allDays ? undefined : date, status, q, page, size: PAGE_SIZE }),
    placeholderData: keepPreviousData,
  })
  const dimensions = organization?.capacityDimensions ?? []
  const editable = canPlan(session.role)

  const setFilter = (key: string, value: string) => {
    const next = new URLSearchParams(params)
    if (value) {
      next.set(key, value)
    } else {
      next.delete(key)
    }
    if (key !== 'pagina') {
      next.delete('pagina')
    }
    setParams(next, { replace: true })
  }

  // Search as the person types, without a request per keystroke
  useEffect(() => {
    const timer = setTimeout(() => {
      if (search.trim() !== q) {
        setFilter('buscar', search.trim())
      }
    }, 300)
    return () => clearTimeout(timer)
    // setFilter changes with every render; the text is what matters
  }, [search, q])

  const columns = useMemo(
    () =>
      helper.columns([
        helper.accessor('externalRef', {
          header: tr('Referencia', 'Reference'),
          // Kind, priority and, when searching every day, the date ride under the reference: fewer columns, so the
          // table fits a 1024 px screen without sliding sideways
          cell: (info) => (
            <span className="cell-stack">
              <strong className="nowrap mono">{info.getValue()}</strong>
              <span className="cell-sub nowrap">
                {allDays && `${shortDate(info.row.original.serviceDate)} · `}
                {ORDER_KIND[info.row.original.kind]}
              </span>
              {info.row.original.priority !== 'NORMAL' && (
                <Badge tone={info.row.original.priority === 'MUST_DELIVER' ? 'danger' : 'warning'}>
                  {PRIORITY[info.row.original.priority]}
                </Badge>
              )}
            </span>
          ),
        }),
        helper.accessor('customerName', {
          header: tr('Cliente', 'Customer'),
          // The address rides under the name: one column less, so the table fits without sliding sideways
          cell: (info) => (
            <span className="cell-stack">
              <span className="clip">{info.getValue()}</span>
              <span className="cell-sub clip">
                {info.row.original.customerCode}
                {info.row.original.address && ` · ${info.row.original.address}`}
              </span>
            </span>
          ),
        }),
        helper.accessor('status', {
          header: tr('Estado', 'Status'),
          cell: (info) => <Badge tone={ORDER_TONE[info.getValue()]}>{ORDER_STATUS[info.getValue()]}</Badge>,
        }),
        helper.accessor('demand', {
          header: tr('Carga', 'Load'),
          cell: (info) => <span className="nowrap">{quantities(info.getValue(), dimensions)}</span>,
        }),
        helper.display({
          id: 'window',
          header: tr('Ventana', 'Window'),
          cell: ({ row }) => (
            <span className="nowrap">
              {row.original.windowOpens || row.original.windowCloses
                ? `${shortTime(row.original.windowOpens) || '…'}–${shortTime(row.original.windowCloses) || '…'}`
                : tr('Del cliente', 'Customer’s')}
            </span>
          ),
        }),
        helper.accessor('amountDueCents', {
          header: tr('Cobro', 'Payment'),
          meta: { align: 'end' },
          cell: (info) => (
            <span className="nowrap">{info.getValue() ? money(info.getValue(), info.row.original.currency) : '—'}</span>
          ),
        }),
        helper.display({
          id: 'actions',
          header: () => <span className="sr-only">{tr('Acciones', 'Actions')}</span>,
          cell: ({ row }) =>
            editable && (canRescheduleOrder(row.original.status) || canCancelOrder(row.original.status)) ? (
              // A click here acts on the order; anywhere else on the row opens it
              <span className="row-actions" onClick={(event) => event.stopPropagation()}>
                {row.original.status === 'PENDING' && (
                  <button
                    type="button"
                    className="icon-button"
                    title={tr('Agregar a una ruta', 'Add to a route')}
                    aria-label={tr(
                      `Agregar el pedido ${row.original.externalRef} a una ruta`,
                      `Add order ${row.original.externalRef} to a route`,
                    )}
                    onClick={() => setDialog({ kind: 'add-to-route', order: row.original })}
                  >
                    <MapPinPlus />
                  </button>
                )}
                {canRescheduleOrder(row.original.status) && (
                  <button
                    type="button"
                    className="icon-button"
                    title={tr('Cambiar de día', 'Change day')}
                    aria-label={tr(`Cambiar de día el pedido ${row.original.externalRef}`, `Change the day of order ${row.original.externalRef}`)}
                    onClick={() => setDialog({ kind: 'reschedule', order: row.original })}
                  >
                    <CalendarSync />
                  </button>
                )}
                {canCancelOrder(row.original.status) && (
                  <button
                    type="button"
                    className="icon-button"
                    title={tr('Cancelar pedido', 'Cancel order')}
                    aria-label={tr(`Cancelar el pedido ${row.original.externalRef}`, `Cancel order ${row.original.externalRef}`)}
                    onClick={() => setDialog({ kind: 'cancel', order: row.original })}
                  >
                    <XCircle />
                  </button>
                )}
              </span>
            ) : null,
        }),
      ]),
    [dimensions, editable, allDays],
  )

  const refresh = () => queryClient.invalidateQueries({ queryKey: ['orders'] })

  return (
    <section className="page">
      <PageHeader
        eyebrow={
          <>
            <CalendarClock />
            <span className="capitalize">{longDate(date)}</span>
          </>
        }
        title={tr('Pedidos', 'Orders')}
        description={tr(
          'Lo que hay que entregar o recoger cada día. Captúralos uno a uno o importa un archivo CSV o Excel.',
          'What has to be delivered or picked up each day. Enter them one by one or import a CSV or Excel file.',
        )}
        actions={
          editable && (
            <>
              <button type="button" className="secondary" onClick={() => setDialog({ kind: 'import' })}>
                <FileUp />
                {tr('Importar archivo', 'Import file')}
              </button>
              <button type="button" onClick={() => setDialog({ kind: 'new' })}>
                <Plus />
                {tr('Nuevo pedido', 'New order')}
              </button>
            </>
          )
        }
      />
      <div className="filter-bar">
        <div className="field">
          <span className="field-label">{tr('Día de servicio', 'Service day')}</span>
          <DateNav value={date} onChange={(next) => setFilter('fecha', next)} label={tr('Día de servicio', 'Service day')} />
        </div>
        <div className="field orders-search">
          <span className="field-label">{tr('Buscar', 'Search')}</span>
          <span className="input-icon">
            <Search />
            <input
              type="search"
              placeholder={tr('Folio o cliente', 'Reference or customer')}
              aria-label={tr('Buscar por folio o cliente', 'Search by reference or customer')}
              value={search}
              maxLength={100}
              onChange={(event) => setSearch(event.target.value)}
            />
          </span>
          {q && (
            <label className="check">
              <input
                type="checkbox"
                checked={allDays}
                onChange={(event) => setFilter('dias', event.target.checked ? 'todos' : '')}
              />
              {tr('En todos los días', 'On every day')}
            </label>
          )}
        </div>
        <div className="field grow full">
          <span className="field-label">{tr('Estado', 'Status')}</span>
          <ChipFilter
            label={tr('Estado', 'Status')}
            value={status || null}
            onChange={(next) => setFilter('estado', next ?? '')}
            options={(Object.entries(ORDER_STATUS) as [OrderStatus, string][]).map(([value, label]) => ({
              value,
              label,
              tone: ORDER_TONE[value],
            }))}
          />
        </div>
      </div>
      <ErrorMessage error={query.error} />
      <DataTable
        columns={columns}
        data={query.data?.items ?? []}
        loading={query.isPending}
        rowKey={(order) => order.id}
        onRowClick={(order) => setDialog({ kind: 'detail', order })}
        emptyIcon={Package}
        emptyTitle={q ? tr(`Ningún pedido coincide con «${q}»`, `No order matches “${q}”`) : tr('No hay pedidos con estos filtros', 'No orders with these filters')}
        empty={
          q
            ? allDays
              ? tr('Revisa el folio o el nombre del cliente.', 'Check the reference or the customer’s name.')
              : tr('Prueba en todos los días o con otro estado.', 'Try every day or another status.')
            : status
              ? tr('Prueba con otro estado o con otro día.', 'Try another status or another day.')
              : tr('Captura un pedido o importa el archivo del día.', 'Enter an order or import the day’s file.')
        }
        emptyAction={
          editable &&
          !status &&
          !q && (
            <>
              <button type="button" className="secondary" onClick={() => setDialog({ kind: 'import' })}>
                <FileUp />
                {tr('Importar archivo', 'Import file')}
              </button>
              <button type="button" onClick={() => setDialog({ kind: 'new' })}>
                <Plus />
                {tr('Nuevo pedido', 'New order')}
              </button>
            </>
          )
        }
        footer={
          query.data &&
          query.data.total > 0 && (
            <Pager
              page={page}
              size={PAGE_SIZE}
              total={query.data.total}
              onPage={(next) => setFilter('pagina', String(next))}
            />
          )
        }
      />

      {dialog?.kind === 'import' && (
        <ImportDialog
          title={tr(`Importar pedidos del ${date}`, `Import orders for ${date}`)}
          help={
            <p>
              {tr('Una fila por pedido con', 'One row per order with')} <code>referencia</code>, <code>cliente</code>{' '}
              {tr('(su código) y una columna por cada medida de carga', '(its code) and one column per load measure')} (
              {dimensions
                .map((dimension) =>
                  tr(
                    `${dimensionLabel(dimension).toLowerCase()} en ${dimensionUnit(dimension)}`,
                    `${dimensionLabel(dimension).toLowerCase()} in ${dimensionUnit(dimension)}`,
                  ),
                )
                .join(', ')}
              ). {tr('Opcionales:', 'Optional:')} <code>tipo</code>, <code>prioridad</code>, <code>ventana</code> (08:00-12:00),{' '}
              <code>cobro</code>, <code>notas</code> {tr('y', 'and')} <code>fecha</code>.{' '}
              {tr('Sin fecha, los pedidos son del día elegido.', 'Without a date, the orders belong to the chosen day.')}
            </p>
          }
          run={(file, dryRun, skipInvalid) => orders.import(file, date, dryRun, skipInvalid)}
          onClose={() => setDialog(null)}
          onApplied={() => void refresh()}
        />
      )}
      {dialog?.kind === 'new' && (
        <NewOrderDialog
          date={date}
          dimensions={dimensions}
          currency={organization?.currency ?? 'MXN'}
          onClose={() => setDialog(null)}
          onCreated={() => {
            setDialog(null)
            toast.success(tr('Pedido guardado', 'Order saved'), tr('Ya aparece como pendiente del día.', 'It now shows as pending for the day.'))
            void refresh()
          }}
        />
      )}
      {dialog?.kind === 'detail' && (
        <OrderDetail
          order={dialog.order}
          onClose={() => setDialog(null)}
          onReschedule={() => setDialog({ kind: 'reschedule', order: dialog.order })}
          onCancel={() => setDialog({ kind: 'cancel', order: dialog.order })}
          onAddToRoute={() => setDialog({ kind: 'add-to-route', order: dialog.order })}
        />
      )}
      {dialog?.kind === 'add-to-route' && <AddToRouteDialog order={dialog.order} onClose={() => setDialog(null)} />}
      {dialog?.kind === 'cancel' && (
        <CancelDialog
          order={dialog.order}
          onClose={() => setDialog(null)}
          onDone={() => {
            toast.success(tr(`Pedido ${dialog.order.externalRef} cancelado`, `Order ${dialog.order.externalRef} cancelled`))
            setDialog(null)
            void refresh()
          }}
        />
      )}
      {dialog?.kind === 'reschedule' && (
        <RescheduleDialog
          order={dialog.order}
          onClose={() => setDialog(null)}
          onDone={() => {
            toast.success(tr(`Pedido ${dialog.order.externalRef} movido de día`, `Order ${dialog.order.externalRef} moved to another day`))
            setDialog(null)
            void refresh()
          }}
        />
      )}
    </section>
  )
}

const optionalNumber = (value: unknown) => (value === '' || value === null ? undefined : Number(value))

const orderSchema = z
  .object({
    externalRef: z.string().trim().min(1, tr('Escribe la referencia.', 'Enter the reference.')).max(60),
    customerCode: z.string().trim().min(1, tr('Busca el cliente por código o nombre.', 'Find the customer by code or name.')).max(40),
    serviceDate: z.iso.date(tr('Elige el día.', 'Choose the day.')),
    kind: z.enum(['DELIVERY', 'PICKUP', 'DELIVERY_AND_RETURN']),
    priority: z.enum(['NORMAL', 'HIGH', 'MUST_DELIVER']),
    demand: z.array(
      z.number({ error: tr('Escribe una cantidad.', 'Enter a quantity.') }).min(0, tr('No puede ser negativa.', 'It cannot be negative.')),
    ),
    windowOpens: z.string(),
    windowCloses: z.string(),
    amountDue: z.number().min(0, tr('No puede ser negativo.', 'It cannot be negative.')).optional(),
    notes: z.string().max(500),
  })
  .refine((order) => !order.windowOpens || !order.windowCloses || order.windowOpens < order.windowCloses, {
    path: ['windowCloses'],
    message: tr('Debe cerrar después de abrir.', 'It must close after it opens.'),
  })

type OrderForm = z.infer<typeof orderSchema>

function NewOrderDialog({
  date,
  dimensions,
  currency,
  onClose,
  onCreated,
}: {
  date: string
  dimensions: CapacityDimension[]
  currency: string
  onClose: () => void
  onCreated: () => void
}) {
  const form = useForm<OrderForm>({
    resolver: zodResolver(orderSchema),
    defaultValues: {
      externalRef: '',
      customerCode: '',
      serviceDate: date,
      kind: 'DELIVERY',
      priority: 'NORMAL',
      demand: dimensions.map(() => 0),
      windowOpens: '',
      windowCloses: '',
      notes: '',
    },
  })
  const create = useMutation({
    mutationFn: (values: OrderForm) =>
      orders.create({
        externalRef: values.externalRef,
        customerCode: values.customerCode,
        serviceDate: values.serviceDate,
        kind: values.kind,
        priority: values.priority,
        demand: values.demand.map((value, index) => toBaseUnits(value, dimensions[index])),
        windowOpens: values.windowOpens || null,
        windowCloses: values.windowCloses || null,
        amountDueCents: values.amountDue === undefined ? null : Math.round(values.amountDue * 100),
        notes: values.notes || null,
      }),
    onSuccess: onCreated,
  })
  const errors = form.formState.errors

  return (
    <Modal
      title={tr('Nuevo pedido', 'New order')}
      description={tr('Queda pendiente para el día que elijas.', 'It stays pending for the day you choose.')}
      icon={PackagePlus}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={form.handleSubmit((values) => create.mutate(values))} noValidate>
        <div className="form-section">{tr('Pedido', 'Order')}</div>
        <Field label={tr('Referencia', 'Reference')} error={errors.externalRef?.message}>
          <input {...form.register('externalRef')} />
        </Field>
        <Field label={tr('Cliente', 'Customer')} error={errors.customerCode?.message}>
          <Controller
            control={form.control}
            name="customerCode"
            render={({ field }) => <CustomerInput {...field} invalid={Boolean(errors.customerCode)} />}
          />
        </Field>
        <Field label={tr('Día de servicio', 'Service day')} error={errors.serviceDate?.message}>
          <Controller
            control={form.control}
            name="serviceDate"
            render={({ field }) => <DateInput {...field} invalid={Boolean(errors.serviceDate)} />}
          />
        </Field>
        <Field label={tr('Tipo', 'Type')}>
          <select {...form.register('kind')}>
            {Object.entries(ORDER_KIND).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        <Field label={tr('Prioridad', 'Priority')}>
          <select {...form.register('priority')}>
            {Object.entries(PRIORITY).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </select>
        </Field>
        <div className="form-section">{tr('Carga', 'Load')}</div>
        {dimensions.map((dimension, index) => (
          <Field
            key={dimension}
            label={`${dimensionLabel(dimension)} (${dimensionUnit(dimension)})`}
            error={errors.demand?.[index]?.message}
          >
            <input
              type="number"
              min={0}
              step="any"
              {...form.register(`demand.${index}`, { setValueAs: optionalNumber })}
            />
          </Field>
        ))}
        <div className="form-section">{tr('Entrega', 'Delivery')}</div>
        <Field label={tr('Recibe desde', 'Receives from')} hint={tr('Vacío: el horario del cliente.', 'Empty: the customer’s hours.')}>
          <Controller
            control={form.control}
            name="windowOpens"
            render={({ field }) => (
              <TimeInput {...field} invalid={Boolean(errors.windowOpens)} placeholder={tr('La del cliente', 'The customer’s')} />
            )}
          />
        </Field>
        <Field label={tr('Recibe hasta', 'Receives until')} error={errors.windowCloses?.message}>
          <Controller
            control={form.control}
            name="windowCloses"
            render={({ field }) => (
              <TimeInput {...field} invalid={Boolean(errors.windowCloses)} placeholder={tr('La del cliente', 'The customer’s')} />
            )}
          />
        </Field>
        <Field label={tr(`Cobro al entregar (${currency})`, `Payment on delivery (${currency})`)} error={errors.amountDue?.message}>
          <input type="number" min={0} step="0.01" {...form.register('amountDue', { setValueAs: optionalNumber })} />
        </Field>
        <Field label={tr('Notas', 'Notes')} error={errors.notes?.message} className="span-all">
          <textarea rows={2} {...form.register('notes')} />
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
            {tr('Guardar pedido', 'Save order')}
          </button>
        </div>
      </form>
    </Modal>
  )
}

function CancelDialog({ order, onClose, onDone }: { order: OrderView; onClose: () => void; onDone: () => void }) {
  const [reason, setReason] = useState('')
  const cancel = useMutation({ mutationFn: () => orders.cancel(order.id, reason), onSuccess: onDone })
  return (
    <Modal
      title={tr(`Cancelar el pedido ${order.externalRef}`, `Cancel order ${order.externalRef}`)}
      description={`${order.customerName} · ${order.serviceDate}`}
      icon={XCircle}
      tone="danger"
      onClose={onClose}
    >
      <div className="stack">
        <p className="muted">{tr('Un pedido cancelado ya no entra en ningún plan.', 'A cancelled order no longer goes into any plan.')}</p>
        <Field label={tr('Motivo', 'Reason')}>
          <input value={reason} maxLength={200} onChange={(event) => setReason(event.target.value)} />
        </Field>
        <ErrorMessage error={cancel.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Volver', 'Back')}
          </button>
          <button type="button" className="danger" disabled={cancel.isPending} onClick={() => cancel.mutate()}>
            {cancel.isPending && <ButtonSpinner />}
            {tr('Cancelar pedido', 'Cancel order')}
          </button>
        </div>
      </div>
    </Modal>
  )
}

function RescheduleDialog({
  order,
  onClose,
  onDone,
}: {
  order: OrderView
  onClose: () => void
  onDone: () => void
}) {
  const [serviceDate, setServiceDate] = useState(addDays(order.serviceDate, 1))
  const [reason, setReason] = useState('')
  const reschedule = useMutation({
    mutationFn: () => orders.reschedule(order.id, serviceDate, reason),
    onSuccess: onDone,
  })
  return (
    <Modal
      title={tr(`Cambiar de día el pedido ${order.externalRef}`, `Change the day of order ${order.externalRef}`)}
      description={tr(`${order.customerName} · hoy es del ${order.serviceDate}`, `${order.customerName} · now on ${order.serviceDate}`)}
      icon={CalendarSync}
      onClose={onClose}
    >
      <div className="stack">
        <p className="muted">{tr('Vuelve a quedar pendiente en el día nuevo.', 'It becomes pending again on the new day.')}</p>
        <Field label={tr('Nuevo día', 'New day')}>
          <DateInput value={serviceDate} min={today()} onChange={setServiceDate} />
        </Field>
        <Field label={tr('Motivo', 'Reason')}>
          <input value={reason} maxLength={200} onChange={(event) => setReason(event.target.value)} />
        </Field>
        <ErrorMessage error={reschedule.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Volver', 'Back')}
          </button>
          <button
            type="button"
            disabled={!serviceDate || reschedule.isPending}
            onClick={() => reschedule.mutate()}
          >
            {reschedule.isPending && <ButtonSpinner />}
            {tr('Cambiar día', 'Change day')}
          </button>
        </div>
      </div>
    </Modal>
  )
}
