import { ExternalLink, Mail, MessageCircle, Send } from 'lucide-react'
import { Fragment, type ReactNode } from 'react'
import { Link } from 'react-router'
import type { NoticeView } from '../api/types'
import { Drawer } from '../components/Drawer'
import { Badge } from '../components/ui'
import { dateTime, longDate, timeOfDay } from '../lib/format'
import { NOTICE_CHANNEL, NOTICE_KIND, NOTICE_STATUS, NOTICE_TONE } from '../lib/labels'
import { tr } from '../lib/i18n'

// The names the WhatsApp templates give their variables, as people read them
const TEMPLATE_VALUE: Record<string, string> = {
  cliente: tr('Cliente', 'Customer'),
  empresa: tr('Empresa', 'Company'),
  chofer: tr('Chofer', 'Driver'),
  hora: tr('Hora estimada', 'Estimated time'),
  pedidos: tr('Pedidos', 'Orders'),
  motivo: tr('Motivo', 'Reason'),
  enlace: tr('Enlace de seguimiento', 'Tracking link'),
}

/** Links in a message, clickable; the rest as written. */
function withLinks(text: string): ReactNode {
  return text.split(/(https?:\/\/\S+)/g).map((part, index) =>
    /^https?:\/\//.test(part) ? (
      <a key={index} href={part} target="_blank" rel="noreferrer">
        {part}
      </a>
    ) : (
      <Fragment key={index}>{part}</Fragment>
    ),
  )
}

/**
 * One notice in a side panel: what the customer read, when it left, whether the provider confirmed it, and why it
 * failed if it did.
 */
export function NoticeDetail({ notice, onClose }: { notice: NoticeView; onClose: () => void }) {
  const whatsapp = notice.channel === 'WHATSAPP'
  const failed = notice.status === 'FAILED'
  const confirmed = notice.status === 'DELIVERED' || notice.status === 'READ'
  const steps = [
    { label: tr('Se preparó', 'Prepared'), time: timeOfDay(notice.createdAt), state: 'done' },
    failed
      ? {
          label: tr('No salió', 'Did not go out'),
          time: tr(
            `${notice.attempts} ${notice.attempts === 1 ? 'intento' : 'intentos'}`,
            `${notice.attempts} ${notice.attempts === 1 ? 'attempt' : 'attempts'}`,
          ),
          state: 'late',
        }
      : {
          label: tr('Se envió', 'Sent'),
          time: notice.sentAt ? timeOfDay(notice.sentAt) : tr('En cola', 'Queued'),
          state: notice.sentAt ? 'done' : 'current',
        },
    {
      label: whatsapp ? tr('WhatsApp confirma', 'WhatsApp confirms') : tr('Entrega', 'Delivery'),
      time: confirmed
        ? NOTICE_STATUS[notice.status]
        : whatsapp
          ? tr('Sin confirmar', 'Not confirmed')
          : tr('El correo no confirma', 'Email does not confirm'),
      state: confirmed ? 'done' : 'todo',
    },
  ]
  const values = Object.entries(notice.templateValues ?? {})

  return (
    <Drawer
      lead={whatsapp ? <MessageCircle /> : <Mail />}
      title={NOTICE_KIND[notice.kind].label}
      subtitle={`${notice.customerName ?? tr('Cliente', 'Customer')} · ${NOTICE_CHANNEL[notice.channel]}`}
      badge={<Badge tone={NOTICE_TONE[notice.status]}>{NOTICE_STATUS[notice.status]}</Badge>}
      onClose={onClose}
    >
      <ol className="timeline">
        {steps.map((step) => (
          <li key={step.label} className={step.state}>
            <span className="timeline-dot" aria-hidden />
            <small>{step.label}</small>
            <strong>{step.time}</strong>
          </li>
        ))}
      </ol>

      {notice.lastError && (
        <div className={`alert ${failed ? 'alert-error' : 'alert-warning'}`} role="status">
          <strong>
            {failed
              ? tr('Por qué no salió', 'Why it did not go out')
              : tr(
                  `Falló el intento ${notice.attempts}; se reintenta solo`,
                  `Attempt ${notice.attempts} failed; it retries on its own`,
                )}
          </strong>
          <small>{notice.lastError}</small>
        </div>
      )}

      <section className="drawer-section">
        <h3>{whatsapp ? <MessageCircle /> : <Mail />} {tr('Mensaje', 'Message')}</h3>
        <p className="drawer-hint">{NOTICE_KIND[notice.kind].hint}.</p>
        {whatsapp ? (
          <div className="message-bubble whatsapp">
            <small className="message-meta">
              {tr('Plantilla', 'Template')} <span className="mono">{notice.templateName ?? '—'}</span>
            </small>
            {values.length > 0 ? (
              <dl className="facts">
                {values.map(([name, value]) => (
                  <Fragment key={name}>
                    <dt>{TEMPLATE_VALUE[name] ?? name}</dt>
                    <dd className="message-value">{value ? withLinks(value) : <span className="muted">{tr('Vacío', 'Empty')}</span>}</dd>
                  </Fragment>
                ))}
              </dl>
            ) : (
              <p className="message-text">{notice.body ? withLinks(notice.body) : '—'}</p>
            )}
          </div>
        ) : (
          <div className="message-bubble">
            {notice.subject && <strong className="message-subject">{notice.subject}</strong>}
            <p className="message-text">{notice.body ? withLinks(notice.body) : '—'}</p>
          </div>
        )}
      </section>

      <section className="drawer-section">
        <h3>
          <Send /> {tr('Envío', 'Sending')}
        </h3>
        <dl className="facts">
          <dt>{tr('Canal', 'Channel')}</dt>
          <dd>{NOTICE_CHANNEL[notice.channel]}</dd>
          <dt>{tr('Para', 'To')}</dt>
          <dd className="mono">{notice.recipient}</dd>
          <dt>{tr('Día de la entrega', 'Delivery day')}</dt>
          <dd className="capitalize">{longDate(notice.serviceDate)}</dd>
          <dt>{tr('Se preparó', 'Prepared')}</dt>
          <dd>{dateTime(notice.createdAt)}</dd>
          <dt>{tr('Se envió', 'Sent')}</dt>
          <dd>{notice.sentAt ? dateTime(notice.sentAt) : failed ? tr('No salió', 'Did not go out') : tr('Todavía no', 'Not yet')}</dd>
          <dt>{tr('Intentos', 'Attempts')}</dt>
          <dd>{notice.attempts}</dd>
        </dl>
        <Link to={`/monitoreo/rutas/${notice.routeId}`} className="button secondary sm">
          <ExternalLink />
          {tr('Ver la ruta', 'See the route')}
        </Link>
      </section>
    </Drawer>
  )
}
