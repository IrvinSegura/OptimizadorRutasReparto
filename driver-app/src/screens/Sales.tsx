import { DIMENSION_UNITS, type Dimension } from '@shared'
import {
  CalendarX2,
  Check,
  ChevronRight,
  Lock,
  MapPin,
  Moon,
  Navigation,
  Phone,
  RefreshCw,
  ShoppingBag,
  Sun,
  Wifi,
  WifiOff,
  X,
  XCircle,
} from 'lucide-react'
import { useEffect, useMemo, useState, useSyncExternalStore } from 'react'
import { Choices, Field, Screen, Spinner, SubmitBar } from '../components/ui'
import { cachedSalesDay, db } from '../offline/db'
import { longDay, load } from '../lib/format'
import { useLive } from '../lib/hooks'
import {
  composeSalesDay,
  flushSales,
  lastQuantities,
  onSalesError,
  recordSale,
  salesError,
  startSalesLoop,
  toBase,
  type SalesDay,
  type SalesVisit,
  type SalesVisitStatus,
} from '../sales/sales'
import { useTheme } from '../lib/theme'

const NO_ORDER_REASONS = {
  STOCKED: 'Tiene inventario',
  CLOSED: 'Estaba cerrado',
  NO_MANAGER: 'No estaba el encargado',
  OTHER: 'Otro motivo',
} as const

type NoOrderReason = keyof typeof NO_ORDER_REASONS

const STATUS: Record<SalesVisitStatus, { label: string; tone: string }> = {
  PENDING: { label: 'Por visitar', tone: 'badge' },
  ORDERED: { label: 'Pidió', tone: 'badge badge-success' },
  NO_ORDER: { label: 'Sin pedido', tone: 'badge badge-warning' },
}

function unitOf(dimension: string) {
  return DIMENSION_UNITS[dimension as Dimension] ?? { factor: 1, one: dimension.toLowerCase(), many: dimension.toLowerCase() }
}

/**
 * The app for a sales rep: today's stores in order, and for each the order taken or why there was none. Works
 * without signal; what the rep records reaches the office when it comes back.
 */
export function SalesWorkday({ repName, onLock }: { repName: string; onLock: () => void }) {
  const server = useLive(cachedSalesDay)
  const queue = useLive(() => db.salesOutbox.orderBy('seq').toArray())
  const [online, setOnline] = useState(() => navigator.onLine)
  const [open, setOpen] = useState<string | null>(null)
  const [theme, toggleTheme] = useTheme()

  useEffect(() => startSalesLoop(), [])
  useEffect(() => {
    const update = () => setOnline(navigator.onLine)
    window.addEventListener('online', update)
    window.addEventListener('offline', update)
    return () => {
      window.removeEventListener('online', update)
      window.removeEventListener('offline', update)
    }
  }, [])

  const pending = useMemo(() => (queue ?? []).filter((item) => item.state === 'pending'), [queue])
  const sendError = useSyncExternalStore(onSalesError, salesError)
  const rejected = useMemo(() => (queue ?? []).filter((item) => item.state === 'rejected'), [queue])
  const entered = useMemo(
    () => (queue ?? []).filter((item) => item.state !== 'rejected').map((item) => item.action),
    [queue],
  )
  const day: SalesDay | null = useMemo(
    () =>
      server
        ? composeSalesDay(
            server.day,
            pending.map((item) => item.action),
          )
        : null,
    [server, pending],
  )

  if (!day) {
    return (
      <div className="splash">
        <img src="/icon.svg" alt="" />
        <p>Descargando tus visitas…</p>
        <Spinner />
        <button className="secondary" onClick={() => void flushSales()}>
          <RefreshCw />
          Reintentar
        </button>
      </div>
    )
  }

  const visit = open ? day.route?.visits.find((item) => item.id === open) : undefined
  return (
    <div className="app">
      <header className="topbar">
        <div className="topbar-inner container">
          <span className="brand">
            <img src="/icon.svg" alt="" />
            <span className="brand-text">
              <strong>Mis visitas</strong>
              <small>{repName}</small>
            </span>
          </span>
          <span className="grow" />
          <span className={`sync-pill ${online ? 'online' : 'offline'}`} role="status">
            {online ? <Wifi /> : <WifiOff />}
            <span className="sync-label">{online ? 'En línea' : 'Sin señal'}</span>
            {pending.length > 0 && <span className="sync-count">{pending.length}</span>}
          </span>
          <span className="topbar-divider" />
          <button className="icon-button" onClick={() => void flushSales()} aria-label="Sincronizar" title="Sincronizar">
            <RefreshCw />
          </button>
          <button
            className="icon-button"
            onClick={toggleTheme}
            aria-label={theme === 'dark' ? 'Usar tema claro' : 'Usar tema oscuro'}
            title={theme === 'dark' ? 'Tema claro' : 'Tema oscuro'}
          >
            {theme === 'dark' ? <Sun /> : <Moon />}
          </button>
          <button className="icon-button" onClick={onLock} aria-label="Bloquear" title="Bloquear">
            <Lock />
          </button>
        </div>
      </header>

      {sendError && (
        <div className="banners container">
          <div className="banner danger">{sendError}</div>
        </div>
      )}
      {rejected.length > 0 && (
        <div className="banners container">
          {rejected.map((item) => {
            const store = day.route?.visits.find((candidate) => candidate.id === item.action.visitId)
            return (
              <div key={item.id} className="banner danger">
                <XCircle />
                <span className="grow">
                  <strong>{item.action.type === 'ORDER' ? 'Pedido' : 'Sin pedido'}</strong>
                  {store?.customerName ? ` en ${store.customerName}` : ''}: {item.message ?? 'la oficina no lo aceptó'}
                </span>
                <button className="link small" onClick={() => void db.salesOutbox.delete(item.id)}>
                  Entendido
                </button>
              </div>
            )
          })}
        </div>
      )}

      <main className="container">
        {visit ? (
          <VisitScreen
            day={day}
            visit={visit}
            previous={lastQuantities(visit.id, entered)}
            onBack={() => setOpen(null)}
          />
        ) : (
          <VisitList day={day} onOpen={setOpen} />
        )}
      </main>
    </div>
  )
}

function VisitList({ day, onOpen }: { day: SalesDay; onOpen: (id: string) => void }) {
  if (!day.route || day.route.visits.length === 0) {
    return (
      <div className="card empty">
        <CalendarX2 />
        <div>
          <h2>Sin visitas para hoy</h2>
          <p className="muted">No tienes tiendas que visitar el {longDay(day.date).toLowerCase()}.</p>
        </div>
        <button className="secondary block" onClick={() => void flushSales()}>
          <RefreshCw />
          Buscar de nuevo
        </button>
      </div>
    )
  }
  const visits = day.route.visits
  const done = visits.filter((visit) => visit.status !== 'PENDING').length
  const ordered = visits.filter((visit) => visit.status === 'ORDERED').length
  return (
    <section className="screen screen-wide">
      <div className="card sales-hero">
        <div className="grow">
          <h1>{longDay(day.date)}</h1>
          <p className="muted">
            {done} de {visits.length} tiendas visitadas · {ordered} con pedido · se entregan el{' '}
            {longDay(day.deliveryDate).toLowerCase()}
          </p>
        </div>
        <div
          className="meter"
          role="progressbar"
          aria-label="Visitas hechas"
          aria-valuemin={0}
          aria-valuemax={visits.length}
          aria-valuenow={done}
        >
          <span style={{ width: `${Math.round((done / visits.length) * 100)}%` }} />
        </div>
      </div>
      <ol className="stops">
        {visits.map((visit) => (
          <li key={visit.id} className={`status-${visit.status === 'PENDING' ? 'pending' : 'delivered'}`}>
            <button className="stop-row" onClick={() => onOpen(visit.id)}>
              <span className="sequence" aria-hidden>
                {visit.status === 'ORDERED' ? <Check /> : visit.status === 'NO_ORDER' ? <X /> : (visit.sequence ?? '·')}
              </span>
              <span className="stop-body">
                <span className="stop-line">
                  <strong>{visit.customerName ?? 'Tienda'}</strong>
                  <span className="stop-time num">{visit.arrivesAt ? visit.arrivesAt.slice(0, 5) : ''}</span>
                </span>
                {visit.address && <small className="stop-address">{visit.address}</small>}
                <span className="stop-meta">
                  <span className={STATUS[visit.status].tone}>{STATUS[visit.status].label}</span>
                  {visit.status === 'PENDING' && visit.expected && (
                    <span className="muted">Suele pedir {load(visit.expected, day.dimensions)}</span>
                  )}
                  {visit.sequence === null && <span className="badge badge-warning">Fuera de la jornada</span>}
                </span>
              </span>
              <ChevronRight className="chevron" />
            </button>
          </li>
        ))}
      </ol>
    </section>
  )
}

function VisitScreen({
  day,
  visit,
  previous,
  onBack,
}: {
  day: SalesDay
  visit: SalesVisit
  previous: number[] | null
  onBack: () => void
}) {
  const start = previous ?? visit.expected ?? day.dimensions.map(() => 0)
  const [amounts, setAmounts] = useState<string[]>(() =>
    day.dimensions.map((dimension, index) => {
      const value = (start[index] ?? 0) / unitOf(dimension).factor
      return value > 0 ? String(Math.round(value * 100) / 100) : ''
    }),
  )
  const [notes, setNotes] = useState('')
  const [noOrder, setNoOrder] = useState(false)
  const [reason, setReason] = useState<NoOrderReason>('STOCKED')
  const [other, setOther] = useState('')
  const quantities = day.dimensions.map((dimension, index) => toBase(Number(amounts[index]) || 0, unitOf(dimension).factor))
  const empty = quantities.every((quantity) => quantity === 0)
  const maps = visit.point
    ? `https://www.google.com/maps/dir/?api=1&destination=${visit.point.latitude},${visit.point.longitude}`
    : null

  const order = async () => {
    await recordSale({ visitId: visit.id, type: 'ORDER', quantities, notes: notes.trim() || null })
    onBack()
  }
  const skip = async () => {
    const text = reason === 'OTHER' ? other.trim() || NO_ORDER_REASONS.OTHER : NO_ORDER_REASONS[reason]
    await recordSale({ visitId: visit.id, type: 'NO_ORDER', reason: text })
    onBack()
  }

  return (
    <Screen
      title={visit.customerName ?? 'Tienda'}
      subtitle={[visit.label, visit.address].filter(Boolean).join(' · ')}
      onBack={onBack}
      backLabel="Visitas"
    >
      <div className="row sales-links">
        {maps && (
          <a className="secondary button" href={maps} target="_blank" rel="noreferrer">
            <Navigation />
            Cómo llegar
          </a>
        )}
        {visit.phone && (
          <a className="secondary button" href={`tel:${visit.phone.replace(/[^0-9+]/g, '')}`}>
            <Phone />
            Llamar
          </a>
        )}
      </div>
      {visit.status !== 'PENDING' && (
        <p className="muted">
          {visit.status === 'ORDERED'
            ? 'Ya levantaste su pedido; si lo cambias, se actualiza mientras no salga a ruta.'
            : `Marcada sin pedido${visit.noOrderReason ? `: ${visit.noOrderReason}` : ''}. Aún puedes levantarle pedido.`}
        </p>
      )}

      {noOrder ? (
        <div className="stack">
          <Choices label="Por qué no pidió" options={NO_ORDER_REASONS} value={reason} onChange={setReason} columns={1} />
          {reason === 'OTHER' && (
            <Field label="Cuál">
              <input value={other} maxLength={200} onChange={(event) => setOther(event.target.value)} />
            </Field>
          )}
          <SubmitBar>
            <button className="secondary" onClick={() => setNoOrder(false)}>
              Regresar al pedido
            </button>
            <button className="lg" onClick={() => void skip()}>
              <X />
              Guardar sin pedido
            </button>
          </SubmitBar>
        </div>
      ) : (
        <div className="stack">
          {visit.expected && !previous && (
            <p className="muted sales-hint">
              <MapPin /> Lleno con lo que suele pedir; ajústalo con lo que te diga.
            </p>
          )}
          {day.dimensions.map((dimension, index) => (
            <Field key={dimension} label={`Cantidad (${unitOf(dimension).many})`}>
              <input
                type="number"
                inputMode="decimal"
                min={0}
                step="any"
                value={amounts[index]}
                onChange={(event) =>
                  setAmounts((current) => current.map((value, at) => (at === index ? event.target.value : value)))
                }
              />
            </Field>
          ))}
          <Field label="Notas para la entrega">
            <input value={notes} maxLength={500} onChange={(event) => setNotes(event.target.value)} />
          </Field>
          <SubmitBar>
            <button className="secondary" onClick={() => setNoOrder(true)}>
              No pidió
            </button>
            <button className="lg" disabled={empty} onClick={() => void order()}>
              <ShoppingBag />
              {visit.status === 'ORDERED' ? 'Actualizar pedido' : 'Guardar pedido'}
            </button>
          </SubmitBar>
        </div>
      )}
    </Screen>
  )
}
