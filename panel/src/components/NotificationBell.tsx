import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Bell, Check, CheckCheck, Clock, MapPinOff, PackageX, Route as RouteIcon, Store, Truck, Wrench, type LucideIcon } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { Link, useLocation } from 'react-router'
import { alerts as alertsApi } from '../api/endpoints'
import { useSession } from '../api/session'
import type { AlertKind, AlertView } from '../api/types'
import { timeOfDay, today } from '../lib/format'
import { ALERT_KIND, CUSTOMER_REQUEST, INCIDENT_KINDS, canPlan } from '../lib/labels'
import { defaultRange, useInbox, type InboxItem } from '../messages/inbox'
import { groupAlerts, type AlertGroup } from '../monitoring/alert-groups'
import { ButtonSpinner, ErrorMessage } from './ui'
import './notification-bell.css'
import { tr } from '../lib/i18n'

/** How many of each kind the panel lists; the rest wait on their own page. */
const MAX_SHOWN = 6

const ALERT_ICON: Partial<Record<AlertKind, LucideIcon>> = {
  RUNNING_LATE: Clock,
  OFF_ROUTE: RouteIcon,
  OUTSIDE_GEOFENCE: MapPinOff,
  STOP_FAILED: PackageX,
  VEHICLE_CHECK: Wrench,
}

function messageLine(item: InboxItem): { icon: LucideIcon; title: string; detail: string } {
  if (item.source === 'driver') {
    const { thread } = item
    return {
      icon: Truck,
      title: `${thread.driverName ?? tr('Chofer', 'Driver')} · ${thread.vehicleName}`,
      detail: thread.lastBody ?? thread.incident.description ?? INCIDENT_KINDS[thread.incident.kind] ?? tr('Incidente', 'Incident'),
    }
  }
  if (item.source === 'chat') {
    const { chat } = item
    return {
      icon: Truck,
      title: `${chat.driverName}${chat.vehicleName ? ` · ${chat.vehicleName}` : ''}`,
      detail: chat.lastBody,
    }
  }
  const { request } = item
  return {
    icon: Store,
    title: request.customerName ?? tr('Cliente', 'Customer'),
    detail: request.message ?? CUSTOMER_REQUEST[request.kind],
  }
}

function alertLine(group: AlertGroup): string {
  const alert: AlertView = group.shown
  const more = group.pending.length > 1 ? tr(` (${group.pending.length} avisos)`, ` (${group.pending.length} alerts)`) : ''
  return [alert.vehicleName, alert.customerName].filter(Boolean).join(' · ') + more
}

/**
 * What waits on the office, from the top bar on every screen: messages nobody answered this week and today's alerts
 * nobody marked as seen. Each line opens where it is handled; reports from stores show as messages, not twice. Who
 * can plan also marks alerts as seen right here, one by one or all of today's at once.
 */
export function NotificationBell({ enabled }: { enabled: boolean }) {
  const location = useLocation()
  const session = useSession()
  const queryClient = useQueryClient()
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)
  const date = today()
  const week = defaultRange(date)
  // Same cache entries as Messages, Monitoring and the sidebar, so all of them agree
  const inbox = useInbox(week.from, week.to, enabled)
  const alerts = useQuery({
    queryKey: ['alerts', date],
    queryFn: () => alertsApi.day(date),
    refetchInterval: 60_000,
    enabled,
  })

  const markSeen = useMutation({
    // Acknowledging twice changes nothing on the server, so retrying a partial "all" is safe
    mutationFn: (ids: string[]) => Promise.all(ids.map((id) => alertsApi.acknowledge(id))),
    onSettled: () => {
      void queryClient.invalidateQueries({ queryKey: ['alerts'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-requests'] })
    },
  })

  useEffect(() => setOpen(false), [location.pathname, location.search])

  useEffect(() => {
    if (!open) {
      return
    }
    const onPointer = (event: PointerEvent) => {
      if (!root.current?.contains(event.target as Node)) {
        setOpen(false)
      }
    }
    const onKey = (event: KeyboardEvent) => event.key === 'Escape' && setOpen(false)
    document.addEventListener('pointerdown', onPointer)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('pointerdown', onPointer)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  const messages = inbox.items.filter((item) => item.pending)
  // A late truck raises an alert each time it is checked: one line per route, and closed ones no longer count
  const unseen = groupAlerts((alerts.data ?? []).filter((alert) => alert.kind !== 'CUSTOMER_REQUEST')).filter(
    (group) => group.pending.length > 0,
  )
  const idsOf = (groups: AlertGroup[]) => groups.flatMap((group) => group.pending.map((alert) => alert.id))
  const total = messages.length + unseen.length
  const label =
    total === 0
      ? tr('Notificaciones', 'Notifications')
      : tr(`Notificaciones: ${total} pendiente(s)`, `Notifications: ${total} pending`)
  const canMark = canPlan(session.role)
  const marking = markSeen.isPending ? (markSeen.variables ?? []) : []

  return (
    <div className="menu notif" ref={root}>
      <button
        type="button"
        className="icon-button notif-button"
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-label={label}
        title={label}
        onClick={() => setOpen((value) => !value)}
      >
        <Bell />
        {total > 0 && <span className="notif-dot">{total > 99 ? '99+' : total}</span>}
      </button>
      {open && (
        <div className="menu-panel notif-panel" role="dialog" aria-label={tr('Notificaciones', 'Notifications')}>
          <header className="notif-head">
            <strong>{tr('Notificaciones', 'Notifications')}</strong>
            {total > 0 && <small className="muted">{tr(`${total} pendiente(s)`, `${total} pending`)}</small>}
          </header>
          {total === 0 ? (
            <div className="notif-empty">
              <CheckCheck />
              <p>
                {tr(
                  'Nada pendiente. Aquí aparecen los mensajes sin responder y las alertas del día.',
                  'Nothing pending. Unanswered messages and the day’s alerts show up here.',
                )}
              </p>
            </div>
          ) : (
            <div className="notif-scroll">
              {messages.length > 0 && (
                <section>
                  <h3 className="menu-label">{tr('Mensajes sin responder', 'Unanswered messages')}</h3>
                  <ul className="notif-list">
                    {messages.slice(0, MAX_SHOWN).map((item) => {
                      const line = messageLine(item)
                      const Icon = line.icon
                      return (
                        <li key={item.key}>
                          <Link to={`/mensajes?abrir=${item.key}`} className="notif-item">
                            <span className={`notif-mark ${item.source}`}>
                              <Icon />
                            </span>
                            <span className="notif-text">
                              <strong>{line.title}</strong>
                              <small>{line.detail}</small>
                            </span>
                            <small className="muted">{timeOfDay(item.at)}</small>
                          </Link>
                        </li>
                      )
                    })}
                  </ul>
                  {messages.length > MAX_SHOWN && (
                    <Link to="/mensajes" className="notif-more">
                      {tr(`y ${messages.length - MAX_SHOWN} más en Mensajes`, `and ${messages.length - MAX_SHOWN} more in Messages`)}
                    </Link>
                  )}
                </section>
              )}
              {unseen.length > 0 && (
                <section>
                  <div className="notif-section-head">
                    <h3 className="menu-label">{tr('Alertas de hoy sin ver', 'Today’s unseen alerts')}</h3>
                    {canMark && unseen.length > 1 && (
                      <button
                        type="button"
                        className="link notif-all"
                        disabled={markSeen.isPending}
                        onClick={() => markSeen.mutate(idsOf(unseen))}
                      >
                        {tr('Marcar todas como vistas', 'Mark all as seen')}
                      </button>
                    )}
                  </div>
                  <ErrorMessage error={markSeen.error} />
                  <ul className="notif-list">
                    {unseen.slice(0, MAX_SHOWN).map((group) => {
                      const alert = group.shown
                      const Icon = ALERT_ICON[alert.kind] ?? Bell
                      return (
                        <li key={group.key} className="notif-row">
                          <Link to={`/monitoreo?ruta=${alert.routeId}`} className="notif-item">
                            <span
                              className={`notif-mark ${alert.kind === 'STOP_FAILED' || alert.kind === 'VEHICLE_CHECK' ? 'danger' : 'warn'}`}
                            >
                              <Icon />
                            </span>
                            <span className="notif-text">
                              <strong>{ALERT_KIND[alert.kind]}</strong>
                              <small>{alertLine(group)}</small>
                            </span>
                            <small className="muted">{timeOfDay(alert.createdAt)}</small>
                          </Link>
                          {canMark && (
                            <button
                              type="button"
                              className="icon-button notif-seen"
                              aria-label={`${tr('Marcar como vista', 'Mark as seen')}: ${ALERT_KIND[alert.kind]} · ${alertLine(group)}`}
                              title={tr('Marcar como vista', 'Mark as seen')}
                              disabled={markSeen.isPending}
                              onClick={() => markSeen.mutate(idsOf([group]))}
                            >
                              {marking.includes(alert.id) ? <ButtonSpinner /> : <Check />}
                            </button>
                          )}
                        </li>
                      )
                    })}
                  </ul>
                  {unseen.length > MAX_SHOWN && (
                    <Link to="/monitoreo" className="notif-more">
                      {tr(`y ${unseen.length - MAX_SHOWN} más en Monitoreo`, `and ${unseen.length - MAX_SHOWN} more in Monitoring`)}
                    </Link>
                  )}
                </section>
              )}
            </div>
          )}
          <footer className="notif-foot">
            <Link to="/mensajes" className="button ghost sm">
              {tr('Ver mensajes', 'See messages')}
            </Link>
            <Link to="/monitoreo" className="button ghost sm">
              {tr('Ir a Monitoreo', 'Go to Monitoring')}
            </Link>
          </footer>
        </div>
      )}
    </div>
  )
}
