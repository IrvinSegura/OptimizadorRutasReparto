import {
  AlertTriangle,
  Bell,
  CalendarX2,
  History,
  Lock,
  MapPin,
  MessagesSquare,
  Moon,
  Phone,
  RefreshCw,
  Route as RouteIcon,
  Sun,
  Sunrise,
  Wifi,
  WifiOff,
  XCircle,
} from 'lucide-react'
import { lazy, Suspense, useEffect, useMemo, useState } from 'react'
import { changeText, changesTitle } from '../route/changes'
import { LoadScreen } from './Load'
import { cachedDay, db, pendingChanges } from '../offline/db'
import { ACTION_NAMES, rejection } from '../lib/format'
import { dismissGap, onPosition, startTracking } from '../device/gps'
import { useLive, useSyncState, useTrackingHealth } from '../lib/hooks'
import { subscribe, type PushState } from '../device/push'
import { composeDay, stopWithin } from '../offline/local'
import { DeliverScreen, FailScreen, FinishScreen, IncidentScreen } from './Forms'
import { startEtaLoop } from '../route/etas'
import { ChatScreen } from './Chat'
import { HistoryScreen } from './History'
import { IncidentsScreen } from './Incidents'
import { usePlace } from './navigation'
import { RouteScreen, StopScreen } from './Route'
import { ErrorText, Spinner } from '../components/ui'
import { acknowledgeChanges, dismissSuggestion, enqueue, startSyncLoop, syncNow } from '../offline/sync'
import { useTheme } from '../lib/theme'
import type { DriverDay, Stop } from '../api/types'

// The map library weighs more than the rest of the app: it loads when the driver opens the map
const RouteMapScreen = lazy(() => import('./RouteMap').then((module) => ({ default: module.RouteMapScreen })))

/** The driver's day: the route, its stops and every screen they open. */
export function Workday({ driverName, onLock }: { driverName: string; onLock: () => void }) {
  const server = useLive(cachedDay)
  const queue = useLive(() => db.outbox.orderBy('seq').toArray())
  const sync = useSyncState()
  const [place, go] = usePlace()
  const [gpsError, setGpsError] = useState<string | null>(null)
  const [nearby, setNearby] = useState<Stop | null>(null)
  const [dismissed, setDismissed] = useState<string[]>([])
  const [theme, toggleTheme] = useTheme()
  const changes = useLive(pendingChanges)
  const health = useTrackingHealth()
  const [push, setPush] = useState<PushState | null>(null)
  const [awakeDismissed, setAwakeDismissed] = useState(false)

  useEffect(() => startSyncLoop(), [])

  // A phone that already allowed the notices renews its subscription on every start; the rest are asked below
  useEffect(() => {
    subscribe(false).then(setPush, () => setPush(null))
  }, [])

  const enablePush = async () => {
    try {
      setPush(await subscribe(true))
    } catch {
      setPush('ask')
    }
  }

  const pending = useMemo(() => (queue ?? []).filter((item) => item.state === 'pending'), [queue])
  const rejected = useMemo(() => (queue ?? []).filter((item) => item.state === 'rejected'), [queue])
  const day: DriverDay | null = useMemo(
    () =>
      server
        ? composeDay(
            server.day,
            pending.map((item) => item.action),
          )
        : null,
    [server, pending],
  )
  const route = day?.route ?? null
  const trackedRoute = route?.status === 'STARTED' ? route.id : null

  useEffect(() => {
    if (!trackedRoute) {
      return
    }
    setGpsError(null)
    return startTracking(trackedRoute, setGpsError)
  }, [trackedRoute])

  // On the street the arrival times follow where the truck is, not the morning's plan
  useEffect(() => (trackedRoute ? startEtaLoop(trackedRoute) : undefined), [trackedRoute])

  // Inside a customer's geofence the app offers to mark the arrival, with or without signal
  useEffect(() => {
    if (!day) {
      return
    }
    return onPosition((position) => setNearby(stopWithin(day, position)))
  }, [day])

  if (!day) {
    return (
      <div className="splash">
        <img src="/icon.svg" alt="" />
        <p>Descargando tu ruta…</p>
        {sync.error ? <ErrorText>{sync.error}</ErrorText> : <Spinner />}
        <button className="secondary" onClick={() => void syncNow()}>
          <RefreshCw />
          Reintentar
        </button>
      </div>
    )
  }

  const serverSuggestion =
    sync.suggestion && route?.stops.find((stop) => stop.id === sync.suggestion!.stopId && stop.status === 'PENDING')
  const suggested = serverSuggestion ?? nearby
  // While the driver is already at a stop there is nothing to propose
  const atAStop = route?.stops.some((stop) => stop.status === 'ARRIVED') ?? false
  const showSuggestion =
    suggested &&
    suggested.status === 'PENDING' &&
    !atAStop &&
    !dismissed.includes(suggested.id) &&
    route?.status === 'STARTED'

  const arrive = async (stop: Stop) => {
    dismissSuggestion()
    await enqueue({ kind: 'ARRIVE', routeId: stop.routeId, stopId: stop.id })
    go({ name: 'stop', stopId: stop.id })
  }

  const dismissRejected = async (id: string) => {
    const item = await db.outbox.get(id)
    await db.outbox.delete(id)
    if (item) {
      await db.files.bulkDelete([
        ...(item.action.photoIds ?? []),
        ...(item.action.signatureId ? [item.action.signatureId] : []),
      ])
    }
  }

  const tracking = route?.status === 'STARTED'
  const showGap = tracking && health.gapMinutes !== null
  const showAwake = tracking && !health.awake && !awakeDismissed
  // Asked once the driver is working, not on the sign-in screen
  const showPush = push === 'ask' && route !== null && route.status !== 'COMPLETED'
  const officePhone = day.settings.officePhone ? `tel:${day.settings.officePhone.replace(/[^0-9+]/g, '')}` : null

  const stopOf = (id: string) => route?.stops.find((stop) => stop.id === id)
  let screen
  if (!route) {
    screen =
      place.name === 'history' ? (
        <HistoryScreen day={day} go={go} />
      ) : place.name === 'chat' ? (
        <ChatScreen day={day} go={go} />
      ) : place.name === 'incidents' ? (
        <IncidentsScreen day={day} incidentId={place.incidentId} go={go} />
      ) : (
        <div className="card empty">
          <CalendarX2 />
          <div>
            <h2>Sin ruta para hoy</h2>
            <p className="muted">No tienes ruta asignada para el {day.serviceDate}.</p>
          </div>
          <button className="secondary block" onClick={() => void syncNow()}>
            <RefreshCw />
            Buscar de nuevo
          </button>
          <button className="secondary block" onClick={() => go({ name: 'history' })}>
            <History />
            Ver días anteriores
          </button>
          <button className="secondary block" onClick={() => go({ name: 'chat' })}>
            <MessagesSquare />
            Escribir a la oficina
          </button>
        </div>
      )
  } else {
    const stop = 'stopId' in place && place.stopId ? stopOf(place.stopId) : undefined
    switch (place.name) {
      case 'stop':
        screen = stop ? <StopScreen day={day} stop={stop} go={go} /> : <RouteScreen day={day} go={go} />
        break
      case 'deliver':
        screen = stop ? <DeliverScreen day={day} stop={stop} go={go} /> : <RouteScreen day={day} go={go} />
        break
      case 'fail':
        screen = stop ? <FailScreen day={day} stop={stop} go={go} /> : <RouteScreen day={day} go={go} />
        break
      case 'incident':
        screen = <IncidentScreen day={day} stopId={place.stopId} go={go} />
        break
      case 'finish':
        screen = <FinishScreen day={day} go={go} />
        break
      case 'load':
        screen = <LoadScreen day={day} go={go} />
        break
      case 'map':
        screen = (
          <Suspense fallback={<Spinner />}>
            <RouteMapScreen day={day} go={go} />
          </Suspense>
        )
        break
      case 'history':
        screen = <HistoryScreen day={day} go={go} />
        break
      case 'incidents':
        screen = <IncidentsScreen day={day} incidentId={place.incidentId} go={go} />
        break
      case 'chat':
        screen = <ChatScreen day={day} go={go} />
        break
      default:
        screen = <RouteScreen day={day} go={go} />
    }
  }

  return (
    <div className="app">
      <header className="topbar">
        <div className="topbar-inner container">
          <span className="brand">
            <img src="/icon.svg" alt="" />
            <span className="brand-text">
              <strong>Mi ruta</strong>
              <small>{driverName}</small>
            </span>
          </span>
          <span className="grow" />
          <span
            className={`sync-pill ${!sync.online ? 'offline' : sync.syncing ? 'syncing' : 'online'}`}
            role="status"
            title={pending.length > 0 ? `${pending.length} registro(s) por enviar` : undefined}
          >
            {!sync.online ? <WifiOff /> : sync.syncing ? <RefreshCw /> : <Wifi />}
            <span className="sync-label">{!sync.online ? 'Sin señal' : sync.syncing ? 'Enviando…' : 'En línea'}</span>
            {pending.length > 0 && <span className="sync-count">{pending.length}</span>}
          </span>
          <span className="topbar-divider" />
          {officePhone && (
            <a className="icon-button" href={officePhone} aria-label="Llamar a la oficina" title="Llamar a la oficina">
              <Phone />
            </a>
          )}
          <button
            className="icon-button"
            onClick={() => go({ name: 'history' })}
            aria-label="Días anteriores"
            title="Días anteriores"
          >
            <History />
          </button>
          <button className="icon-button" onClick={() => void syncNow()} aria-label="Sincronizar" title="Sincronizar">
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

      {(sync.revoked ||
        gpsError ||
        rejected.length > 0 ||
        showSuggestion ||
        (changes?.changes.length ?? 0) > 0 ||
        showGap ||
        showAwake ||
        showPush) && (
        <div className="banners container">
          {changes && changes.changes.length > 0 && (
            <div className="banner info" role="alert">
              <RouteIcon />
              <span className="grow">
                <strong>{changesTitle(changes.changes)}</strong>
                <ul className="banner-list">
                  {changes.changes.map((change, index) => (
                    <li key={index}>{changeText(change)}</li>
                  ))}
                </ul>
              </span>
              <button className="small" onClick={() => void acknowledgeChanges()}>
                Entendido
              </button>
            </div>
          )}
          {sync.revoked && (
            <div className="banner danger" role="alert">
              <XCircle />
              <span className="grow">Este teléfono fue desactivado. Pide un nuevo enlace en la oficina.</span>
            </div>
          )}
          {gpsError && (
            <div className="banner warning">
              <AlertTriangle />
              <span className="grow">{gpsError}</span>
            </div>
          )}
          {showGap && (
            <div className="banner warning">
              <MapPin />
              <span className="grow">
                Durante {health.gapMinutes} min la oficina no vio tu ubicación: con la pantalla bloqueada o en otra app
                el teléfono deja de enviarla. Mientras manejas, deja <strong>Mi ruta</strong> abierta.
              </span>
              <button className="link small" onClick={dismissGap}>
                Entendido
              </button>
            </div>
          )}
          {showAwake && (
            <div className="banner warning">
              <Sunrise />
              <span className="grow">
                Este teléfono no deja a la app mantener la pantalla encendida. Quita el ahorro de batería o sube el
                tiempo de apagado de pantalla para que tu ubicación siga llegando.
              </span>
              <button className="link small" onClick={() => setAwakeDismissed(true)}>
                Entendido
              </button>
            </div>
          )}
          {showPush && (
            <div className="banner suggest">
              <Bell />
              <span className="grow">Activa los avisos para enterarte si la oficina cambia tu ruta.</span>
              <button className="small" onClick={() => void enablePush()}>
                Activar
              </button>
            </div>
          )}

          {rejected.map((item) => (
            <div key={item.id} className="banner danger">
              <XCircle />
              <span className="grow">
                <strong>{ACTION_NAMES[item.action.kind] ?? item.action.kind}</strong>
                {item.action.stopId && stopOf(item.action.stopId)
                  ? ` en ${stopOf(item.action.stopId)!.customerName}`
                  : ''}
                : {rejection(item.code, item.message)}
              </span>
              <button className="link small" onClick={() => void dismissRejected(item.id)}>
                Entendido
              </button>
            </div>
          ))}

          {showSuggestion && (
            <div className="banner suggest">
              <MapPin />
              <span className="grow">
                ¿Llegaste a <strong>{suggested.customerName}</strong>?
              </span>
              <div className="row">
                <button className="secondary small" onClick={() => setDismissed([...dismissed, suggested.id])}>
                  Todavía no
                </button>
                <button className="small" onClick={() => void arrive(suggested)}>
                  Marcar llegada
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      <main className="container">{screen}</main>
    </div>
  )
}
