import { useQuery } from '@tanstack/react-query'
import {
  CalendarSync,
  ExternalLink,
  MapPin,
  MapPinPlus,
  Package,
  Route as RouteIcon,
  StickyNote,
  Truck,
  XCircle,
} from 'lucide-react'
import { Link } from 'react-router'
import { orders } from '../api/endpoints'
import { useOrganization, useSession } from '../api/session'
import type { OrderView } from '../api/types'
import { Drawer } from '../components/Drawer'
import { Badge, ErrorMessage, Spinner } from '../components/ui'
import { longDate, money, quantities, shortTime } from '../lib/format'
import {
  canCancelOrder,
  canPlan,
  canRescheduleOrder,
  FAILURE_REASONS,
  ORDER_KIND,
  ORDER_STATUS,
  ORDER_TONE,
  PRIORITY,
  SKILLS,
  STOP_STATUS,
  STOP_TONE,
} from '../lib/labels'
import { Delivery, OUTCOME, Timeline } from '../monitoring/StopDetail'
import { tr } from '../lib/i18n'

/**
 * Everything about one order in a side panel: what it carries and when, where it goes, and once a plan placed it,
 * the route, the stop and how the delivery went.
 */
export function OrderDetail({
  order,
  onClose,
  onReschedule,
  onCancel,
  onAddToRoute,
}: {
  order: OrderView
  onClose: () => void
  /** Without them the panel only shows the order, e.g. when opened from a customer */
  onReschedule?: () => void
  onCancel?: () => void
  /** Offered while the order is pending, to put it on a route already published */
  onAddToRoute?: () => void
}) {
  const session = useSession()
  const organization = useOrganization()
  const dimensions = organization?.capacityDimensions ?? []
  const placed = useQuery({ queryKey: ['order-stop', order.id, order.version], queryFn: () => orders.stop(order.id) })
  const route = placed.data?.route
  const stop = route?.stops.find((candidate) => candidate.id === placed.data?.stopId)
  const line = stop?.orders.find((candidate) => candidate.orderId === order.id)
  const reschedulable = canRescheduleOrder(order.status)
  const cancellable = canCancelOrder(order.status)
  const editable = canPlan(session.role) && (reschedulable || cancellable) && onReschedule && onCancel
  const picksUp = order.pickup.some((value) => value > 0)

  return (
    <Drawer
      lead={<Package />}
      title={tr(`Pedido ${order.externalRef}`, `Order ${order.externalRef}`)}
      subtitle={`${order.customerName} · ${order.customerCode}`}
      badge={<Badge tone={ORDER_TONE[order.status]}>{ORDER_STATUS[order.status]}</Badge>}
      onClose={onClose}
      footer={
        editable && (
          <>
            {cancellable && (
              <button type="button" className="secondary danger" onClick={onCancel}>
                <XCircle />
                {tr('Cancelar pedido', 'Cancel order')}
              </button>
            )}
            {reschedulable && (
              <button type="button" className="secondary" onClick={onReschedule}>
                <CalendarSync />
                {tr('Cambiar de día', 'Change day')}
              </button>
            )}
            {order.status === 'PENDING' && onAddToRoute && (
              <button type="button" onClick={onAddToRoute}>
                <MapPinPlus />
                {tr('Agregar a una ruta', 'Add to a route')}
              </button>
            )}
          </>
        )
      }
    >
      {stop && <Timeline stop={stop} eta={undefined} />}

      <section className="drawer-section">
        <h3>
          <Package /> {tr('Pedido', 'Order')}
        </h3>
        <dl className="facts">
          <dt>{tr('Día de servicio', 'Service day')}</dt>
          <dd className="capitalize">{longDate(order.serviceDate)}</dd>
          <dt>{tr('Tipo', 'Type')}</dt>
          <dd>
            {ORDER_KIND[order.kind]}
            {order.priority !== 'NORMAL' && (
              <>
                {' '}
                <Badge tone={order.priority === 'MUST_DELIVER' ? 'danger' : 'warning'}>{PRIORITY[order.priority]}</Badge>
              </>
            )}
          </dd>
          <dt>{tr('Entrega', 'Delivers')}</dt>
          <dd>{quantities(order.demand, dimensions)}</dd>
          {picksUp && (
            <>
              <dt>{tr('Recoge', 'Picks up')}</dt>
              <dd>{quantities(order.pickup, dimensions)}</dd>
            </>
          )}
          <dt>{tr('Ventana', 'Window')}</dt>
          <dd>
            {order.windowOpens || order.windowCloses
              ? `${shortTime(order.windowOpens) || '…'}–${shortTime(order.windowCloses) || '…'}`
              : tr('La del cliente', 'The customer’s')}
          </dd>
          <dt>{tr('Por cobrar', 'To collect')}</dt>
          <dd>{order.amountDueCents ? money(order.amountDueCents, order.currency) : tr('Nada', 'Nothing')}</dd>
          {order.requiredSkills.length > 0 && (
            <>
              <dt>{tr('Requiere', 'Requires')}</dt>
              <dd className="row" style={{ flexWrap: 'wrap', gap: 4 }}>
                {order.requiredSkills.map((skill) => (
                  <Badge key={skill} tone="info" plain>
                    {SKILLS[skill]}
                  </Badge>
                ))}
              </dd>
            </>
          )}
        </dl>
        {order.notes && (
          <p className="note">
            <StickyNote size={14} /> {order.notes}
          </p>
        )}
      </section>

      <section className="drawer-section">
        <h3>
          <MapPin /> {tr('Cliente', 'Customer')}
        </h3>
        <dl className="facts">
          <dt>{tr('Cliente', 'Customer')}</dt>
          <dd>
            {order.customerName} <span className="muted mono">{order.customerCode}</span>
          </dd>
          {order.locationLabel && (
            <>
              <dt>{tr('Lugar', 'Place')}</dt>
              <dd>{order.locationLabel}</dd>
            </>
          )}
          <dt>{tr('Dirección', 'Address')}</dt>
          <dd>{order.address ?? '—'}</dd>
        </dl>
      </section>

      <section className="drawer-section">
        <h3>
          <RouteIcon /> {tr('Ruta', 'Route')}
        </h3>
        <ErrorMessage error={placed.error} />
        {placed.isPending ? (
          <Spinner />
        ) : placed.isError ? null : !route || !stop ? (
          <p className="muted">
            {order.status === 'CANCELLED'
              ? tr('El pedido se canceló antes de salir a ruta.', 'The order was cancelled before going out on a route.')
              : tr('Aún no va en ninguna ruta: entra en el próximo plan de su día.', 'It is not on any route yet: it goes into the next plan for its day.')}
          </p>
        ) : (
          <>
            <dl className="facts">
              <dt>{tr('Vehículo', 'Vehicle')}</dt>
              <dd className="row" style={{ gap: 6 }}>
                <Truck size={14} className="muted" />
                {route.summary.vehicleName}
                {route.summary.plate && <span className="mono muted">{route.summary.plate}</span>}
              </dd>
              <dt>{tr('Chofer', 'Driver')}</dt>
              <dd>{route.summary.driverName ?? tr('Sin chofer', 'No driver')}</dd>
              <dt>{tr('Parada', 'Stop')}</dt>
              <dd>
                {tr(`${stop.sequence} de ${route.stops.length}`, `${stop.sequence} of ${route.stops.length}`)}{' '}
                <Badge tone={STOP_TONE[stop.status]}>{STOP_STATUS[stop.status]}</Badge>
              </dd>
              {line?.outcome && (
                <>
                  <dt>{tr('Este pedido', 'This order')}</dt>
                  <dd>
                    <Badge tone={OUTCOME[line.outcome].tone}>{OUTCOME[line.outcome].label}</Badge>
                    {line.reason && (
                      <small className="muted"> · {FAILURE_REASONS[line.reason] ?? line.reason}</small>
                    )}
                  </dd>
                </>
              )}
            </dl>
            <Link to={`/monitoreo/rutas/${route.summary.id}`} className="button secondary sm">
              <ExternalLink />
              {tr('Ver la ruta', 'See the route')}
            </Link>
          </>
        )}
      </section>

      {stop && route && <Delivery stop={stop} currency={route.summary.currency} />}
    </Drawer>
  )
}
