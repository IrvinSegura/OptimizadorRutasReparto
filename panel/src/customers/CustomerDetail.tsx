import { useMutation, useQuery } from '@tanstack/react-query'
import { Clock, Link2, Link2Off, Mail, MapPin, MapPinPlus, Package, Pencil, Phone, StickyNote, Store, UserRound } from 'lucide-react'
import { useState } from 'react'
import { customers, notifications, orders } from '../api/endpoints'
import { useSession } from '../api/session'
import type { LocationView, OrderView } from '../api/types'
import { Drawer } from '../components/Drawer'
import { LocationPicker } from '../components/LocationPicker'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, ErrorMessage, Modal, Spinner } from '../components/ui'
import { longDate, receivingHours } from '../lib/format'
import { canPlan, GEOCODE_STATUS, NOTICE_LANGUAGE, ORDER_STATUS, ORDER_TONE, SKILLS } from '../lib/labels'
import { EditCustomerDialog, LocationDialog } from './CustomerEdit'
import { tr } from '../lib/i18n'

const RECENT_ORDERS = 10

/**
 * Everything about one store in a side panel: who to talk to, where it receives and at what time, and its latest
 * orders, each of which opens on its own.
 */
export function CustomerDetail({
  customerId,
  onClose,
  onOrder,
}: {
  customerId: string
  onClose: () => void
  onOrder: (order: OrderView) => void
}) {
  const customer = useQuery({ queryKey: ['customer', customerId], queryFn: () => customers.get(customerId) })
  const recent = useQuery({
    queryKey: ['orders', 'customer', customerId],
    queryFn: () => orders.search({ customerId, page: 0, size: RECENT_ORDERS }),
  })
  const data = customer.data
  const main = data?.locations[0]
  const session = useSession()
  const editable = canPlan(session.role)
  const [editing, setEditing] = useState<'customer' | 'new-location' | LocationView | null>(null)

  return (
    <Drawer
      lead={<Store />}
      title={data?.name ?? tr('Cliente', 'Customer')}
      subtitle={data && tr(`Código ${data.code}`, `Code ${data.code}`)}
      badge={
        main && (
          <Badge tone={main.geocodeStatus === 'CONFIRMED' ? 'success' : 'warning'}>
            {GEOCODE_STATUS[main.geocodeStatus] ?? main.geocodeStatus}
          </Badge>
        )
      }
      onClose={onClose}
      footer={
        editable &&
        data && (
          <>
            <button type="button" className="secondary" onClick={() => setEditing('new-location')}>
              <MapPinPlus />
              {tr('Agregar dirección', 'Add address')}
            </button>
            <button type="button" onClick={() => setEditing('customer')}>
              <Pencil />
              {tr('Editar cliente', 'Edit customer')}
            </button>
          </>
        )
      }
    >
      <ErrorMessage error={customer.error} />
      {customer.isPending && <Spinner />}
      {data && (
        <>
          <section className="drawer-section">
            <h3>
              <UserRound /> {tr('Contacto', 'Contact')}
            </h3>
            <dl className="facts">
              <dt>{tr('Encargado', 'Contact person')}</dt>
              <dd>{data.contactName ?? '—'}</dd>
              <dt>{tr('Avisos en', 'Notices in')}</dt>
              <dd>{NOTICE_LANGUAGE[data.language ?? 'es']}</dd>
              <dt>{tr('Teléfono', 'Phone')}</dt>
              <dd>
                {data.phone ? (
                  <a href={`tel:${data.phone}`} className="row" style={{ gap: 4 }}>
                    <Phone size={14} /> {data.phone}
                  </a>
                ) : (
                  '—'
                )}
              </dd>
              <dt>{tr('Correo', 'Email')}</dt>
              <dd>
                {data.email ? (
                  <a href={`mailto:${data.email}`} className="row" style={{ gap: 4 }}>
                    <Mail size={14} /> {data.email}
                  </a>
                ) : (
                  '—'
                )}
              </dd>
            </dl>
          </section>

          {data.locations.map((location, index) => (
            <Location
              key={location.id}
              location={location}
              main={index === 0}
              onEdit={editable ? () => setEditing(location) : undefined}
              shareable={editable}
            />
          ))}

          <section className="drawer-section">
            <h3>
              <Package /> {tr('Últimos pedidos', 'Latest orders')}
            </h3>
            <ErrorMessage error={recent.error} />
            {recent.isPending ? (
              <Spinner />
            ) : recent.data?.items.length ? (
              <ul className="order-lines">
                {recent.data.items.map((order) => (
                  <li key={order.id}>
                    <button type="button" className="order-line-button" onClick={() => onOrder(order)}>
                      <span className="grow">
                        <strong>{tr(`Pedido ${order.externalRef}`, `Order ${order.externalRef}`)}</strong>
                        <small className="muted capitalize">{longDate(order.serviceDate)}</small>
                      </span>
                      <Badge tone={ORDER_TONE[order.status]}>{ORDER_STATUS[order.status]}</Badge>
                    </button>
                  </li>
                ))}
              </ul>
            ) : (
              <p className="muted">{tr('Todavía no tiene pedidos.', 'No orders yet.')}</p>
            )}
          </section>
        </>
      )}
      {data && editing === 'customer' && (
        <EditCustomerDialog customer={data} onClose={() => setEditing(null)} onArchived={onClose} />
      )}
      {data && editing === 'new-location' && (
        <LocationDialog customerId={data.id} canArchive={false} onClose={() => setEditing(null)} />
      )}
      {data && editing && typeof editing === 'object' && (
        <LocationDialog
          customerId={data.id}
          location={editing}
          canArchive={data.locations.length > 1}
          onClose={() => setEditing(null)}
        />
      )}
    </Drawer>
  )
}

function Location({
  location,
  main,
  onEdit,
  shareable,
}: {
  location: LocationView
  main: boolean
  onEdit?: () => void
  shareable: boolean
}) {
  const point =
    location.latitude !== null && location.longitude !== null
      ? { latitude: location.latitude, longitude: location.longitude }
      : null
  const place = [location.neighborhood, location.postalCode && tr(`CP ${location.postalCode}`, `ZIP ${location.postalCode}`), location.city, location.state]
    .filter(Boolean)
    .join(', ')
  return (
    <section className="drawer-section">
      <h3>
        <MapPin /> {location.label ?? (main ? tr('Dirección principal', 'Main address') : tr('Otra dirección', 'Other address'))}
        {onEdit && (
          <button
            type="button"
            className="icon-button"
            style={{ marginLeft: 'auto' }}
            title={tr('Editar dirección', 'Edit address')}
            aria-label={tr('Editar dirección', 'Edit address')}
            onClick={onEdit}
          >
            <Pencil />
          </button>
        )}
      </h3>
      <dl className="facts">
        <dt>{tr('Dirección', 'Address')}</dt>
        <dd>
          {location.addressLine}
          {place && <small className="muted block">{place}</small>}
        </dd>
        <dt>
          <Clock size={13} /> {tr('Recibe', 'Receives')}
        </dt>
        <dd>
          {receivingHours(location.windows).map((line) => (
            <span key={line} className="block">
              {line}
            </span>
          ))}
        </dd>
        <dt>{tr('Tiempo de servicio', 'Service time')}</dt>
        <dd>{location.serviceMinutes} min</dd>
        {location.requiredSkills.length > 0 && (
          <>
            <dt>{tr('Requiere', 'Requires')}</dt>
            <dd className="row" style={{ flexWrap: 'wrap', gap: 4 }}>
              {location.requiredSkills.map((skill) => (
                <Badge key={skill} tone="info" plain>
                  {SKILLS[skill]}
                </Badge>
              ))}
            </dd>
          </>
        )}
      </dl>
      {location.accessNotes && (
        <p className="note">
          <StickyNote size={14} /> {location.accessNotes}
        </p>
      )}
      <LocationPicker value={point} height={200} />
      {shareable && <StoreLink locationId={location.id} />}
    </section>
  )
}

/**
 * The store's own page (its suggested order, orders and deliveries, reporting a problem), for the office to send by
 * hand: the same link its notices carry.
 */
function StoreLink({ locationId }: { locationId: string }) {
  const toast = useToast()
  const [revoking, setRevoking] = useState(false)
  const revoke = useMutation({
    mutationFn: () => notifications.revokeStoreLink(locationId),
    onSuccess: () => {
      setRevoking(false)
      toast.success(
        tr('Enlace revocado', 'Link revoked'),
        tr('El anterior ya no abre. Copia el nuevo para mandárselo a la tienda.', 'The old one no longer opens. Copy the new one to send it to the store.'),
      )
    },
  })
  const share = useMutation({
    mutationFn: () => notifications.storeLink(locationId),
    onSuccess: async ({ url }) => {
      try {
        await navigator.clipboard.writeText(url)
        toast.success(tr('Enlace de la tienda copiado', 'Store link copied'), tr('Mándalo por WhatsApp a la tienda.', 'Send it to the store by WhatsApp.'))
      } catch {
        toast.info(tr('Enlace de la tienda', 'Store link'), url)
      }
    },
  })
  return (
    <div className="row" style={{ marginTop: 8 }}>
      <button
        type="button"
        className="secondary"
        onClick={() => share.mutate()}
        disabled={share.isPending}
        title={tr(
          'Su página con el pedido sugerido, sus pedidos y entregas, y para reportar un problema',
          'Its page with the suggested order, its orders and deliveries, and to report a problem',
        )}
      >
        {share.isPending ? <ButtonSpinner /> : <Link2 />}
        {tr('Copiar enlace de la tienda', 'Copy store link')}
      </button>
      <button
        type="button"
        className="secondary"
        onClick={() => setRevoking(true)}
        title={tr('Si el enlace llegó a quien no debía', 'If the link reached the wrong person')}
      >
        <Link2Off />
        {tr('Revocar enlace', 'Revoke link')}
      </button>
      <ErrorMessage error={share.error} />
      {revoking && (
        <Modal
          title={tr('Revocar el enlace de la tienda', 'Revoke the store link')}
          icon={Link2Off}
          tone="danger"
          onClose={() => {
            setRevoking(false)
            revoke.reset()
          }}
        >
          <div className="stack">
            <p className="muted">
              {tr(
                'El enlace que tiene la tienda deja de abrir de inmediato: ya no podrá ver sus pedidos ni confirmar el sugerido con él. El próximo aviso o el botón «Copiar enlace» le darán uno nuevo.',
                'The link the store has stops opening at once: it can no longer see its orders or confirm the suggested one with it. Its next notice or the “Copy link” button gives it a new one.',
              )}
            </p>
            <ErrorMessage error={revoke.error} />
            <div className="actions">
              <button type="button" className="secondary" onClick={() => setRevoking(false)}>
                {tr('Volver', 'Back')}
              </button>
              <button type="button" className="danger" disabled={revoke.isPending} onClick={() => revoke.mutate()}>
                {revoke.isPending && <ButtonSpinner />}
                {tr('Revocar', 'Revoke')}
              </button>
            </div>
          </div>
        </Modal>
      )}
    </div>
  )
}
