import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Clock, PackageCheck, Send } from 'lucide-react'
import { useEffect, useMemo, useState } from 'react'
import { sales } from '../api/endpoints'
import { useSession } from '../api/session'
import type { AutoOrderDay, AutoOrderOffer, AutoOrderSettings, AutoOrderStatus, CapacityDimension, ForecastConfidence } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, DateNav, ErrorMessage, Field, type Tone } from '../components/ui'
import { quantity, shortDate, shortTime } from '../lib/format'
import { tr } from '../lib/i18n'
import { canAdminister, canPlan } from '../lib/labels'

const STATUS: Record<AutoOrderStatus, { label: string; tone: Tone }> = {
  OFFERED: { label: tr('Esperando respuesta', 'Waiting for answer'), tone: 'info' },
  CONFIRMED: { label: tr('Confirmó', 'Confirmed'), tone: 'success' },
  DECLINED: { label: tr('Esta vez no', 'Not this time'), tone: 'neutral' },
  EXPIRED: { label: tr('No respondió', 'No answer'), tone: 'warning' },
}

const CONFIDENCE: Record<ForecastConfidence, string> = {
  HIGH: tr('Solo las más seguras', 'Only the surest'),
  MEDIUM: tr('Seguras y probables', 'Sure and likely'),
  LOW: tr('Todas las que se esperan', 'Every expected store'),
}

/** "20 kg · 3 cajas", leaving out the dimensions with nothing. */
export function loadText(values: number[] | null, dimensions: CapacityDimension[]): string {
  if (!values) {
    return '—'
  }
  const parts = dimensions.flatMap((dimension, index) => (values[index] > 0 ? [quantity(values[index], dimension)] : []))
  return parts.length > 0 ? parts.join(' · ') : '—'
}

/**
 * Auto-orders: the day before a delivery day, each store the forecast expects gets its usual order by WhatsApp (or
 * email) with its own link to confirm it, change the quantities or skip it. The office sees here how they answered.
 */
export function AutoOrders() {
  const session = useSession()
  const planner = canPlan(session.role)
  const queryClient = useQueryClient()
  const toast = useToast()
  // Null shows the next delivery day, which the API knows
  const [date, setDate] = useState<string | null>(null)
  const day = useQuery({ queryKey: ['sales', 'auto-orders', date], queryFn: () => sales.autoOrders(date ?? undefined) })
  const shownDate = date ?? day.data?.deliveryDate ?? null
  const send = useMutation({
    mutationFn: sales.sendAutoOrders,
    onSuccess: ({ sent }) => {
      toast.success(
        sent === 0
          ? tr('No hubo tiendas nuevas a quién mandar', 'There were no new stores to send to')
          : tr(`Se mandó el pedido sugerido a ${sent} tiendas`, `Suggested order sent to ${sent} stores`),
      )
      void queryClient.invalidateQueries({ queryKey: ['sales', 'auto-orders'] })
    },
  })
  const isNext = date === null || date === day.data?.deliveryDate

  return (
    <div className="stack">
      {day.data && <SettingsCard current={day.data.settings} editable={canAdminister(session.role)} />}

      <div className="toolbar sales-day-toolbar">
        {shownDate && <DateNav value={shownDate} onChange={setDate} label={tr('Día de entrega', 'Delivery day')} />}
        {planner && isNext && (
          <button
            type="button"
            className="secondary"
            onClick={() => send.mutate()}
            disabled={send.isPending}
            title={tr(
              'Manda ahora el pedido sugerido a las tiendas que aún no lo tienen, sin esperar la hora de envío',
              'Sends the suggested order now to the stores that do not have it yet, without waiting for the send time',
            )}
          >
            {send.isPending ? <ButtonSpinner /> : <Send />}
            {tr('Mandar ahora', 'Send now')}
          </button>
        )}
      </div>
      <ErrorMessage error={day.error ?? send.error} />
      {day.data && <DaySummary day={day.data} />}
      {day.data && day.data.offers.length > 0 && <OffersTable day={day.data} />}
      {day.data && day.data.offers.length === 0 && (
        <p className="muted sales-empty">
          {tr(
            'No se mandó pedido sugerido para este día. Se manda solo a las tiendas que el pronóstico espera, que tienen WhatsApp o correo, que aún no piden y que ningún vendedor visita el día anterior.',
            'No suggested order was sent for this day. It goes only to stores the forecast expects, that have WhatsApp or email, have not ordered yet and that no rep visits the day before.',
          )}
        </p>
      )}
    </div>
  )
}

function DaySummary({ day }: { day: AutoOrderDay }) {
  if (day.offers.length === 0) {
    return null
  }
  return (
    <p className="sales-summary">
      <span>{tr(`${day.offers.length} tiendas recibieron su pedido sugerido`, `${day.offers.length} stores got their suggested order`)}</span>
      <Badge tone="success">{tr(`${day.confirmed} confirmaron`, `${day.confirmed} confirmed`)}</Badge>
      {day.waiting > 0 && <Badge tone="info">{tr(`${day.waiting} sin responder`, `${day.waiting} not answered yet`)}</Badge>}
      {day.declined > 0 && <Badge tone="neutral">{tr(`${day.declined} dijeron «esta vez no»`, `${day.declined} said “not this time”`)}</Badge>}
      {day.expired > 0 && <Badge tone="warning">{tr(`${day.expired} no respondieron a tiempo`, `${day.expired} did not answer in time`)}</Badge>}
      <span className="muted">
        {tr('Se entregan el', 'Delivered on')} {shortDate(day.deliveryDate).toLowerCase()}
      </span>
    </p>
  )
}

const offerHelper = columnHelper<AutoOrderOffer>()

function OffersTable({ day }: { day: AutoOrderDay }) {
  const columns = useMemo(
    () =>
      offerHelper.columns([
        offerHelper.accessor('customerName', {
          header: tr('Tienda', 'Store'),
          cell: (info) => (
            <div className="results-customer">
              <strong>{info.getValue() ?? '—'}</strong>
              <span className="mono muted">
                {[info.row.original.customerCode, info.row.original.label].filter(Boolean).join(' · ')}
              </span>
            </div>
          ),
        }),
        offerHelper.accessor('suggested', {
          header: tr('Sugerido', 'Suggested'),
          cell: (info) => loadText(info.getValue(), day.dimensions),
        }),
        offerHelper.accessor('ordered', {
          header: tr('Confirmó', 'Confirmed'),
          cell: (info) => {
            const ordered = info.getValue()
            const changed = ordered !== null && ordered.some((value, index) => value !== info.row.original.suggested[index])
            return (
              <span>
                {loadText(ordered, day.dimensions)}
                {changed && (
                  <Badge tone="info" plain>
                    {tr('cambió', 'changed')}
                  </Badge>
                )}
              </span>
            )
          },
        }),
        offerHelper.accessor('status', {
          header: tr('Respuesta', 'Answer'),
          cell: (info) => <Badge tone={STATUS[info.getValue()].tone}>{STATUS[info.getValue()].label}</Badge>,
        }),
        offerHelper.accessor('orderRef', {
          header: tr('Pedido', 'Order'),
          cell: (info) => <span className="mono">{info.getValue() ?? '—'}</span>,
        }),
        offerHelper.accessor('answeredAt', {
          header: tr('Respondió', 'Answered'),
          cell: (info) => (info.getValue() ? shortTime(info.getValue()!) : '—'),
        }),
      ]),
    [day.dimensions],
  )
  return <DataTable columns={columns} data={day.offers} rowKey={(row) => row.id} />
}

function SettingsCard({ current, editable }: { current: AutoOrderSettings; editable: boolean }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const [draft, setDraft] = useState<AutoOrderSettings>(() => normalize(current))
  useEffect(() => setDraft(normalize(current)), [current])
  const save = useMutation({
    mutationFn: () => sales.saveAutoOrderSettings(draft),
    onSuccess: () => {
      toast.success(draft.enabled ? tr('Autopedido encendido', 'Auto-orders on') : tr('Autopedido apagado', 'Auto-orders off'))
      void queryClient.invalidateQueries({ queryKey: ['sales', 'auto-orders'] })
    },
  })
  const dirty = JSON.stringify(draft) !== JSON.stringify(normalize(current))
  return (
    <form
      className="card"
      onSubmit={(event) => {
        event.preventDefault()
        save.mutate()
      }}
    >
      <header className="card-header">
        <div>
          <h2>
            <PackageCheck />
            {tr('Pedido sugerido a las tiendas', 'Suggested order to stores')}
          </h2>
          <p>
            {tr(
              'Un día antes de la entrega, cada tienda que el pronóstico espera recibe por WhatsApp (o correo) lo que suele pedir, con un enlace para confirmarlo, cambiar cantidades o decir «esta vez no». Lo que confirma entra como pedido (AP-…). Necesita la plantilla pedido_sugerido aprobada en WhatsApp Manager (Avisos).',
              'The day before the delivery, each store the forecast expects gets its usual order by WhatsApp (or email), with a link to confirm it, change quantities or say “not this time”. What it confirms becomes an order (AP-…). Needs the pedido_sugerido template approved in WhatsApp Manager (Notices).',
            )}
          </p>
        </div>
      </header>
      <fieldset className="form-grid auto-order-fields" disabled={!editable || save.isPending}>
        <label className="check form-wide">
          <input type="checkbox" checked={draft.enabled} onChange={(event) => setDraft({ ...draft, enabled: event.target.checked })} />
          {tr('Mandar el pedido sugerido cada día', 'Send the suggested order every day')}
        </label>
        <Field label={tr('Se manda a las', 'Sent at')} hint={tr('El día anterior a la entrega', 'The day before the delivery')}>
          <input type="time" value={draft.sendAt} onChange={(event) => setDraft({ ...draft, sendAt: event.target.value })} required />
        </Field>
        <Field label={tr('Pueden responder hasta las', 'Stores can answer until')} hint={tr('Ese mismo día; después ya no cambia', 'That same day; after that it no longer changes')}>
          <input type="time" value={draft.respondBy} onChange={(event) => setDraft({ ...draft, respondBy: event.target.value })} required />
        </Field>
        <Field label={tr('A qué tiendas', 'Which stores')} hint={tr('Según qué tan seguro está el pronóstico', 'By how sure the forecast is')}>
          <select value={draft.minConfidence} onChange={(event) => setDraft({ ...draft, minConfidence: event.target.value as ForecastConfidence })}>
            {(Object.keys(CONFIDENCE) as ForecastConfidence[]).map((level) => (
              <option key={level} value={level}>
                {CONFIDENCE[level]}
              </option>
            ))}
          </select>
        </Field>
      </fieldset>
      <ErrorMessage error={save.error} />
      {editable ? (
        <div className="row">
          <button type="submit" disabled={!dirty || save.isPending}>
            {save.isPending ? <ButtonSpinner /> : <Clock />}
            {tr('Guardar', 'Save')}
          </button>
        </div>
      ) : (
        <p className="muted">{tr('Solo un administrador cambia estos ajustes.', 'Only an administrator changes these settings.')}</p>
      )}
    </form>
  )
}

// The API writes times as 16:00:00; the time inputs and the comparison use 16:00
function normalize(settings: AutoOrderSettings): AutoOrderSettings {
  return { ...settings, sendAt: settings.sendAt.slice(0, 5), respondBy: settings.respondBy.slice(0, 5) }
}
