import { Check, CircleAlert, Flag, PackageCheck, ScanLine, Send, X } from 'lucide-react'
import { useState, type FormEvent, type ReactNode } from 'react'
import { Choices, ErrorText, Field, PhotoPicker, Screen, SignaturePad, SubmitBar } from '../components/ui'
import {
  FAILURE_REASONS,
  INCIDENT_KINDS,
  OUTCOMES,
  OUTCOME_TONE,
  PAYMENT_METHODS,
  load,
  money,
  odometerDigits,
  parseCents,
} from '../lib/format'
import { useGuarded } from '../lib/hooks'
import { currentPoint } from '../device/gps'
import { orderOfCode } from '../device/scan'
import { enqueue } from '../offline/sync'
import type { DriverDay, FailureReason, IncidentKind, OrderOutcome, PaymentMethod, Stop } from '../api/types'
import type { Go } from './navigation'
import { Scanner } from './Scanner'

/** A numbered section of a form: the driver sees how much is left. */
function Step({ n, children }: { n: number; children: ReactNode }) {
  return (
    <div className="card-title step-title">
      <span className="step">{n}</span>
      {children}
    </div>
  )
}

// For showing totals while typing; the submit checks the amount itself with parseCents
function cents(text: string): number {
  return parseCents(text) ?? 0
}

/**
 * The delivery: how each order went, payment, returned containers, photos and the signature.
 */
export function DeliverScreen({ day, stop, go }: { day: DriverDay; stop: Stop; go: Go }) {
  const settings = day.settings
  const charge = settings.cashOnDelivery && stop.amountDueCents > 0
  const [outcomes, setOutcomes] = useState<Record<string, OrderOutcome>>(() =>
    Object.fromEntries(stop.orders.map((order) => [order.orderId, 'DELIVERED' as OrderOutcome])),
  )
  const [reasons, setReasons] = useState<Record<string, string>>({})
  const [receivedBy, setReceivedBy] = useState('')
  const [method, setMethod] = useState<PaymentMethod>('CASH')
  const [collected, setCollected] = useState(charge ? (stop.amountDueCents / 100).toFixed(2) : '')
  const [containers, setContainers] = useState('')
  const [photos, setPhotos] = useState<string[]>([])
  const [signature, setSignature] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)
  // Packages checked against the stop's orders, so the wrong box does not stay at this store
  const [scanning, setScanning] = useState(false)
  const [scanned, setScanned] = useState<string[]>([])
  const [lastScan, setLastScan] = useState<{ code: string; order: string | null } | null>(null)
  const scannable = stop.orders.some((order) => order.orderRef)

  const read = (code: string) => {
    const order = orderOfCode(code, stop.orders)
    setLastScan({ code, order: order ? (order.orderRef ?? order.orderId.slice(0, 8)) : null })
    if (order) {
      setScanned((current) => (current.includes(order.orderId) ? current : [...current, order.orderId]))
    } else {
      // A longer buzz: this package belongs to another customer
      navigator.vibrate?.([80, 60, 80])
    }
  }

  const { busy, guarded } = useGuarded()
  const submit = guarded(async (event: FormEvent) => {
    event.preventDefault()
    if (settings.requirePhoto && photos.length === 0) {
      setError('Toma al menos una foto de la entrega')
      return
    }
    if (charge && parseCents(collected) === null) {
      setError('Escribe lo cobrado solo con números, por ejemplo 1250.50')
      return
    }
    if (settings.requireSignature && !signature) {
      setError('Falta la firma de quien recibe (acéptala después de firmar)')
      return
    }
    const point = await currentPoint()
    await enqueue({
      kind: 'DELIVER',
      routeId: stop.routeId,
      stopId: stop.id,
      latitude: point?.latitude,
      longitude: point?.longitude,
      receivedBy: receivedBy.trim() || null,
      orders: stop.orders.map((order) => ({
        orderId: order.orderId,
        outcome: outcomes[order.orderId],
        reason: outcomes[order.orderId] === 'DELIVERED' ? null : reasons[order.orderId]?.trim() || null,
      })),
      photoIds: photos,
      signatureId: signature,
      paymentMethod: charge ? method : null,
      amountCollectedCents: charge ? (parseCents(collected) ?? 0) : 0,
      returnedContainers: containers ? Number(containers) : 0,
    })
    go({ name: 'route' })
  })

  return (
    <Screen
      title="Registrar entrega"
      subtitle={`${stop.customerName} · Parada ${stop.sequence}`}
      onBack={() => go({ name: 'stop', stopId: stop.id })}
      backLabel="Parada"
      width="wide"
    >
      <form className="form-layout" onSubmit={(event) => void submit(event)}>
        <div className="form-col">
          <div className="card stack">
            <Step n={1}>Pedidos</Step>
            {load(stop.delivery, settings.capacityDimensions) && (
              <p className="muted load-line">Lleva {load(stop.delivery, settings.capacityDimensions)}</p>
            )}
            {scannable && !scanning && (
              <button type="button" className="secondary" onClick={() => setScanning(true)}>
                <ScanLine />
                {scanned.length > 0
                  ? `Escaneados ${scanned.length} de ${stop.orders.length} · seguir`
                  : 'Escanear paquetes'}
              </button>
            )}
            {scanning && <Scanner onCode={read} onClose={() => setScanning(false)} />}
            {lastScan && (
              <p className={`scan-result ${lastScan.order ? 'ok' : 'wrong'}`} role="status">
                {lastScan.order ? <Check /> : <CircleAlert />}
                {lastScan.order
                  ? `Pedido ${lastScan.order} · ${scanned.length} de ${stop.orders.length} escaneados`
                  : `${lastScan.code} no es de esta parada`}
              </p>
            )}
            {stop.orders.map((order) => (
              <div key={order.orderId} className="stack order-line" style={{ gap: 10 }}>
                <strong className="order-head">
                  Pedido {order.orderRef ?? order.orderId.slice(0, 8)}
                  {scanned.includes(order.orderId) && (
                    <span className="badge badge-success">
                      <Check />
                      Escaneado
                    </span>
                  )}
                </strong>
                <div className="segmented" role="radiogroup">
                  {(Object.keys(OUTCOMES) as OrderOutcome[]).map((outcome) => (
                    <button
                      key={outcome}
                      type="button"
                      role="radio"
                      aria-checked={outcomes[order.orderId] === outcome}
                      className={outcomes[order.orderId] === outcome ? `selected tone-${OUTCOME_TONE[outcome]}` : ''}
                      onClick={() => setOutcomes({ ...outcomes, [order.orderId]: outcome })}
                    >
                      {OUTCOMES[outcome]}
                    </button>
                  ))}
                </div>
                {outcomes[order.orderId] !== 'DELIVERED' && (
                  <input
                    placeholder="¿Qué pasó?"
                    value={reasons[order.orderId] ?? ''}
                    onChange={(event) => setReasons({ ...reasons, [order.orderId]: event.target.value })}
                  />
                )}
              </div>
            ))}
          </div>

          <div className="card stack">
            <Step n={2}>{charge ? 'Recibe y cobro' : 'Quién recibe'}</Step>
            {charge && (
              <div className="amount">
                <span>Por cobrar</span>
                <strong>{money(stop.amountDueCents, settings.currency)}</strong>
              </div>
            )}
            <Field label="Nombre de quien recibe">
              <input
                placeholder="Ej. Juan Pérez"
                value={receivedBy}
                onChange={(event) => setReceivedBy(event.target.value)}
                maxLength={120}
              />
            </Field>
            {charge && (
              <>
                <div className="field">
                  <span>Forma de pago</span>
                  <Choices
                    label="Forma de pago"
                    options={PAYMENT_METHODS}
                    value={method}
                    onChange={(next) => {
                      setMethod(next)
                      // On credit nothing is collected now; switching back offers the full amount again
                      if (next === 'CREDIT') {
                        setCollected('0')
                      } else if (method === 'CREDIT') {
                        setCollected((stop.amountDueCents / 100).toFixed(2))
                      }
                    }}
                  />
                </div>
                {method !== 'CREDIT' && (
                  <Field label="Cobrado">
                    <input
                      inputMode="decimal"
                      value={collected}
                      onChange={(event) => setCollected(event.target.value)}
                    />
                  </Field>
                )}
                {cents(collected) < stop.amountDueCents && (
                  <p className="pending-line">
                    Queda pendiente <strong>{money(stop.amountDueCents - cents(collected), settings.currency)}</strong>
                    {method === 'CREDIT' ? ' a crédito' : ''}
                  </p>
                )}
              </>
            )}
            <Field label="Envases devueltos">
              <input
                inputMode="numeric"
                value={containers}
                onChange={(event) => setContainers(event.target.value.replace(/\D/g, '').slice(0, 4))}
              />
            </Field>
          </div>
        </div>
        <div className="form-col">
          <div className="card stack">
            <Step n={3}>Prueba de entrega</Step>
            <PhotoPicker
              ids={photos}
              onChange={setPhotos}
              label={settings.requirePhoto ? 'Fotos (obligatorio)' : 'Fotos'}
            />
            <SignaturePad value={signature} onChange={setSignature} />
          </div>

          {error && <ErrorText>{error}</ErrorText>}
          <SubmitBar>
            {charge && (
              <span className="submit-summary">
                <small>Cobrado</small>
                <strong className="num">{money(cents(collected), settings.currency)}</strong>
              </span>
            )}
            <button className="lg grow" disabled={busy}>
              <PackageCheck />
              Guardar entrega
            </button>
          </SubmitBar>
        </div>
      </form>
    </Screen>
  )
}

/**
 * The stop could not be delivered: why, with a photo as evidence.
 */
export function FailScreen({ day, stop, go }: { day: DriverDay; stop: Stop; go: Go }) {
  const [reason, setReason] = useState<FailureReason>('CUSTOMER_CLOSED')
  const [notes, setNotes] = useState('')
  const [photos, setPhotos] = useState<string[]>([])
  const [error, setError] = useState<string | null>(null)

  const { busy, guarded } = useGuarded()
  const submit = guarded(async (event: FormEvent) => {
    event.preventDefault()
    if (day.settings.requirePhoto && photos.length === 0) {
      setError('Toma una foto como evidencia')
      return
    }
    const point = await currentPoint()
    await enqueue({
      kind: 'FAIL',
      routeId: stop.routeId,
      stopId: stop.id,
      reason,
      notes: notes.trim() || null,
      photoIds: photos,
      latitude: point?.latitude,
      longitude: point?.longitude,
    })
    go({ name: 'route' })
  })

  return (
    <Screen
      title="No se pudo entregar"
      subtitle={`${stop.customerName} · Parada ${stop.sequence}`}
      onBack={() => go({ name: 'stop', stopId: stop.id })}
      backLabel="Parada"
    >
      <form className="stack" onSubmit={(event) => void submit(event)}>
        <div className="card stack">
          <Step n={1}>¿Por qué no se entregó?</Step>
          <Choices label="Motivo" options={FAILURE_REASONS} value={reason} onChange={setReason} columns={1} />
        </div>
        <div className="card stack">
          <Step n={2}>Evidencia</Step>
          <Field label="Comentarios">
            <textarea
              placeholder="Lo que la oficina debe saber"
              value={notes}
              onChange={(event) => setNotes(event.target.value)}
              maxLength={500}
            />
          </Field>
          <PhotoPicker
            ids={photos}
            onChange={setPhotos}
            label={day.settings.requirePhoto ? 'Foto (obligatorio)' : 'Foto'}
          />
        </div>
        {error && <ErrorText>{error}</ErrorText>}
        <SubmitBar>
          <button className="danger lg grow" disabled={busy}>
            <X />
            Guardar no entrega
          </button>
        </SubmitBar>
      </form>
    </Screen>
  )
}

/**
 * Something the office should know now: a breakdown, an accident, a blocked street.
 */
export function IncidentScreen({ day, stopId, go }: { day: DriverDay; stopId: string | null; go: Go }) {
  const [kind, setKind] = useState<IncidentKind>('TRAFFIC')
  const [description, setDescription] = useState('')
  const [photos, setPhotos] = useState<string[]>([])
  const back = () => go(stopId ? { name: 'stop', stopId } : { name: 'route' })
  const stopName = stopId ? day.route!.stops.find((stop) => stop.id === stopId)?.customerName : undefined

  const { busy, guarded } = useGuarded()
  const submit = guarded(async (event: FormEvent) => {
    event.preventDefault()
    const point = await currentPoint()
    await enqueue({
      kind: 'REPORT_INCIDENT',
      routeId: day.route!.id,
      stopId,
      incidentId: crypto.randomUUID(),
      incidentKind: kind,
      description: description.trim() || null,
      photoIds: photos,
      latitude: point?.latitude,
      longitude: point?.longitude,
    })
    back()
  })

  return (
    <Screen
      title="Reportar incidente"
      subtitle={stopName ? `${stopName} · la oficina lo verá al momento` : 'La oficina lo verá al momento'}
      onBack={back}
      backLabel={stopId ? 'Parada' : 'Ruta'}
    >
      <form className="stack" onSubmit={(event) => void submit(event)}>
        <div className="card stack">
          <Step n={1}>¿Qué pasó?</Step>
          <Choices label="Tipo de incidente" options={INCIDENT_KINDS} value={kind} onChange={setKind} columns={1} />
        </div>
        <div className="card stack">
          <Step n={2}>Detalles</Step>
          <Field label="Descripción">
            <textarea
              placeholder="Dónde estás y qué necesitas"
              value={description}
              onChange={(event) => setDescription(event.target.value)}
              maxLength={1000}
            />
          </Field>
          <PhotoPicker ids={photos} onChange={setPhotos} label="Foto" />
        </div>
        <SubmitBar>
          <button className="lg grow" disabled={busy}>
            <Send />
            Enviar a la oficina
          </button>
        </SubmitBar>
      </form>
    </Screen>
  )
}

/**
 * End of the day: the cash counted against what was collected, and the odometer.
 */
export function FinishScreen({ day, go }: { day: DriverDay; go: Go }) {
  const route = day.route!
  const settings = day.settings
  const collected = route.stops
    .filter((stop) => stop.proof?.paymentMethod === 'CASH')
    .reduce((sum, stop) => sum + (stop.proof?.amountCollectedCents ?? 0), 0)
  const [counted, setCounted] = useState((collected / 100).toFixed(2))
  const [notes, setNotes] = useState('')
  const [odometer, setOdometer] = useState('')
  const [error, setError] = useState<string | null>(null)

  const { busy, guarded } = useGuarded()
  const submit = guarded(async (event: FormEvent) => {
    event.preventDefault()
    if (settings.cashOnDelivery && parseCents(counted) === null) {
      setError('Escribe el efectivo contado solo con números, por ejemplo 3250.00')
      return
    }
    if (settings.cashOnDelivery) {
      await enqueue({
        kind: 'CLOSE_CASH',
        routeId: route.id,
        cashCountedCents: parseCents(counted) ?? 0,
        notes: notes.trim() || null,
      })
    }
    await enqueue({ kind: 'COMPLETE_ROUTE', routeId: route.id, odometerKm: odometer ? Number(odometer) : null })
    go({ name: 'route' })
  })

  return (
    <Screen
      title="Terminar ruta"
      subtitle={`${route.vehicleName} · cierre del día`}
      onBack={() => go({ name: 'route' })}
      backLabel="Ruta"
    >
      <form className="stack" onSubmit={(event) => void submit(event)}>
        {settings.cashOnDelivery && (
          <div className="card stack">
            <Step n={1}>Corte de caja</Step>
            <div className="cash">
              <div className="fact">
                <small>Según entregas</small>
                <strong>{money(collected, settings.currency)}</strong>
              </div>
              <div className={`fact${cents(counted) !== collected ? ' off' : ''}`}>
                <small>Contado</small>
                <strong>{money(cents(counted), settings.currency)}</strong>
              </div>
            </div>
            <Field label="Efectivo contado">
              <input inputMode="decimal" value={counted} onChange={(event) => setCounted(event.target.value)} />
            </Field>
            {cents(counted) !== collected && (
              <Field label="¿Por qué no cuadra?">
                <textarea value={notes} onChange={(event) => setNotes(event.target.value)} maxLength={500} />
              </Field>
            )}
          </div>
        )}
        <div className="card stack">
          <Step n={settings.cashOnDelivery ? 2 : 1}>Llegada a la base</Step>
          <Field label="Kilometraje al llegar (opcional)">
            <input
              inputMode="numeric"
              placeholder="Ej. 48390"
              value={odometer}
              onChange={(event) => setOdometer(odometerDigits(event.target.value))}
            />
          </Field>
        </div>
        {error && <ErrorText>{error}</ErrorText>}
        <SubmitBar>
          <button className="lg grow" disabled={busy}>
            <Flag />
            Terminar ruta
          </button>
        </SubmitBar>
      </form>
    </Screen>
  )
}
