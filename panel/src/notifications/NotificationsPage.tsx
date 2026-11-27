import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  BellRing,
  Check,
  Copy,
  Languages,
  History,
  Link2,
  Mail,
  MessageCircle,
  MessageSquareText,
  PlugZap,
  Save,
  Send,
  Star,
  TriangleAlert,
  Unplug,
} from 'lucide-react'
import { useEffect, useState, type ReactNode } from 'react'
import { useSearchParams } from 'react-router'
import { notifications, type TemplateRequest } from '../api/endpoints'
import { useSession } from '../api/session'
import type { NoticeLanguage, NoticeView, NotificationSettingsView, RatingView, WhatsAppChannelView } from '../api/types'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, DateNav, Empty, ErrorMessage, Field, Modal, PageHeader, Spinner, StatCard } from '../components/ui'
import { dateTime, today, timeOfDay } from '../lib/format'
import { NOTICE_CHANNEL, NOTICE_KIND, NOTICE_LANGUAGE, NOTICE_STATUS, NOTICE_TONE, canAdminister } from '../lib/labels'
import { NoticeDetail } from './NoticeDetail'
import { tr } from '../lib/i18n'

type Tab = 'historial' | 'plantillas' | 'whatsapp'

/**
 * What customers hear about their deliveries: the day's notices and ratings, what each notice says, and the
 * WhatsApp number that sends them.
 */
export function NotificationsPage() {
  const session = useSession()
  const admin = canAdminister(session.role)
  const [params, setParams] = useSearchParams()
  const requested = params.get('vista')
  const tab: Tab =
    admin && (requested === 'plantillas' || requested === 'whatsapp') ? requested : 'historial'
  const tabs: { id: Tab; label: string; icon: typeof History }[] = [
    { id: 'historial', label: tr('Historial del día', 'Day history'), icon: History },
    ...(admin
      ? [
          { id: 'plantillas' as Tab, label: tr('Plantillas', 'Templates'), icon: MessageSquareText },
          { id: 'whatsapp' as Tab, label: 'WhatsApp', icon: MessageCircle },
        ]
      : []),
  ]
  return (
    <section className="page">
      <PageHeader
        title={tr('Avisos a clientes', 'Customer notices')}
        description={tr('Cada cliente recibe un WhatsApp o correo cuando sale su ruta, cuando es la siguiente entrega y al cerrarla, con un enlace para seguir el camión y calificar.', 'Each customer gets a WhatsApp or email when their route leaves, when they are the next delivery and when it is closed, with a link to follow the truck and rate it.')}
      />
      <div className="tabs" role="tablist">
        {tabs.map((item) => (
          <button
            key={item.id}
            type="button"
            role="tab"
            aria-selected={tab === item.id}
            onClick={() =>
              setParams(
                (current) => {
                  const next = new URLSearchParams(current)
                  next.set('vista', item.id)
                  return next
                },
                { replace: true },
              )
            }
          >
            <item.icon />
            {item.label}
          </button>
        ))}
      </div>
      {tab === 'historial' && <DayHistory />}
      {tab === 'plantillas' && <SettingsLoader render={(settings) => <Templates settings={settings} />} />}
      {tab === 'whatsapp' && <SettingsLoader render={(settings) => <WhatsApp channel={settings.whatsapp} />} />}
    </section>
  )
}

function SettingsLoader({ render }: { render: (settings: NotificationSettingsView) => ReactNode }) {
  const settings = useQuery({ queryKey: ['notification-settings'], queryFn: notifications.settings })
  if (settings.isPending) {
    return <Spinner />
  }
  if (settings.error) {
    return <ErrorMessage error={settings.error} />
  }
  return <>{render(settings.data)}</>
}

function Stars({ score }: { score: number }) {
  return (
    <span className="stars" aria-label={tr(`${score} de 5`, `${score} of 5`)}>
      {[1, 2, 3, 4, 5].map((value) => (
        <Star key={value} className={value <= score ? 'on' : ''} />
      ))}
    </span>
  )
}

function DayHistory() {
  // In the address, like Monitoring: a reload or a shared link opens the same day
  const [params, setParams] = useSearchParams()
  const date = params.get('fecha') ?? today()
  const setDate = (next: string) =>
    setParams(
      (current) => {
        const updated = new URLSearchParams(current)
        updated.set('fecha', next)
        return updated
      },
      { replace: true },
    )
  const notices = useQuery({ queryKey: ['notices', date], queryFn: () => notifications.day(date), refetchInterval: 30_000 })
  const ratings = useQuery({ queryKey: ['ratings', date], queryFn: () => notifications.ratings(date) })
  const list = notices.data ?? []
  const rated = ratings.data ?? []
  const sent = list.filter(
    (notice) => notice.status !== 'QUEUED' && notice.status !== 'FAILED' && notice.status !== 'SKIPPED',
  ).length
  const failed = list.filter((notice) => notice.status === 'FAILED').length
  const average = rated.length ? rated.reduce((sum, rating) => sum + rating.score, 0) / rated.length : null
  return (
    <div className="stack">
      <div className="toolbar">
        <DateNav value={date} onChange={setDate} />
      </div>
      <div className="stats">
        <StatCard
          label={tr('Avisos enviados', 'Notices sent')}
          value={sent}
          unit={tr(`de ${list.length}`, `of ${list.length}`)}
          icon={Send}
          tone="info"
        />
        <StatCard label={tr('Con falla', 'Failed')} value={failed} icon={TriangleAlert} tone={failed > 0 ? 'danger' : 'success'} />
        <StatCard
          label={tr('Calificación', 'Rating')}
          value={average === null ? '—' : average.toFixed(1)}
          unit={rated.length ? tr(`${rated.length} opiniones`, `${rated.length} reviews`) : tr('sin opiniones', 'no reviews')}
          icon={Star}
          tone="warning"
        />
      </div>
      <ErrorMessage error={notices.error ?? ratings.error} />
      <div className="grid-main">
        <section className="card flush">
          <header className="card-header">
            <h2>
              <Send />
              {tr('Avisos', 'Notices')}
            </h2>
          </header>
          {notices.isPending ? (
            <Spinner />
          ) : list.length === 0 ? (
            <Empty icon={MessageSquareText}>
              {tr('Ningún aviso este día. Salen solos cuando las rutas avanzan.', 'No notices this day. They go out on their own as routes move along.')}
            </Empty>
          ) : (
            <NoticeTable notices={list} />
          )}
        </section>
        <section className="card flush">
          <header className="card-header">
            <h2>
              <Star />
              {tr('Calificaciones', 'Ratings')}
            </h2>
          </header>
          {rated.length === 0 ? (
            <Empty icon={Star}>{tr('Todavía nadie califica sus entregas de este día.', 'Nobody has rated their deliveries for this day yet.')}</Empty>
          ) : (
            <RatingList ratings={rated} />
          )}
        </section>
      </div>
    </div>
  )
}

/** The notices of a day or a stop; each row opens what that notice said and how its delivery went. */
export function NoticeTable({ notices, showCustomer = true }: { notices: NoticeView[]; showCustomer?: boolean }) {
  const [openId, setOpenId] = useState<string | null>(null)
  const open = notices.find((notice) => notice.id === openId)
  return (
    <div className="table-scroll">
      {open && <NoticeDetail notice={open} onClose={() => setOpenId(null)} />}
      <table className="data-table">
        <thead>
          <tr>
            <th>{tr('Hora', 'Time')}</th>
            {showCustomer && <th>{tr('Cliente', 'Customer')}</th>}
            <th>{tr('Aviso', 'Notice')}</th>
            <th>{tr('Canal', 'Channel')}</th>
            <th>{tr('Estado', 'Status')}</th>
          </tr>
        </thead>
        <tbody>
          {notices.map((notice) => (
            <tr key={notice.id} className="clickable" onClick={() => setOpenId(notice.id)}>
              <td className="num">{timeOfDay(notice.sentAt ?? notice.createdAt)}</td>
              {showCustomer && (
                <td>
                  <span className="clip">{notice.customerName ?? '—'}</span>
                </td>
              )}
              <td>
                <button type="button" className="link-plain" onClick={() => setOpenId(notice.id)}>
                  {NOTICE_KIND[notice.kind].label}
                </button>
              </td>
              <td>
                {NOTICE_CHANNEL[notice.channel]}
                <span className="cell-sub">{notice.recipient}</span>
              </td>
              <td>
                <Badge tone={NOTICE_TONE[notice.status]}>{NOTICE_STATUS[notice.status]}</Badge>
                {notice.lastError && <span className="cell-sub text-danger">{notice.lastError}</span>}
                {notice.status === 'QUEUED' && notice.attempts > 0 && (
                  <span className="cell-sub">{tr('Reintento', 'Retry')} {notice.attempts}</span>
                )}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

export function RatingList({ ratings }: { ratings: RatingView[] }) {
  return (
    <ul className="rating-list">
      {ratings.map((rating) => (
        <li key={rating.stopId}>
          <div className="row">
            <strong className="grow">{rating.customerName ?? tr('Cliente', 'Customer')}</strong>
            <Stars score={rating.score} />
          </div>
          {rating.comment && <p>“{rating.comment}”</p>}
          <small className="muted">{dateTime(rating.createdAt)}</small>
        </li>
      ))}
    </ul>
  )
}

function Templates({ settings }: { settings: NotificationSettingsView }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const [emailEnabled, setEmailEnabled] = useState(settings.emailEnabled)
  const [replyTo, setReplyTo] = useState(settings.replyTo ?? '')
  const [alertWhatsapp, setAlertWhatsapp] = useState(settings.alertWhatsapp ?? '')
  const [alertEmail, setAlertEmail] = useState(settings.alertEmail ?? '')
  // Which language's texts are on screen; every language is saved together
  const [language, setLanguage] = useState<NoticeLanguage>('es')
  const [templates, setTemplates] = useState<TemplateRequest[]>(() =>
    settings.templates.map(({ kind, language, enabled, whatsappTemplate, whatsappLanguage, emailSubject, emailBody }) => ({
      kind,
      language,
      enabled,
      whatsappTemplate,
      whatsappLanguage,
      emailSubject,
      emailBody,
    })),
  )
  const save = useMutation({
    mutationFn: () =>
      notifications.saveSettings({
        emailEnabled,
        replyTo: replyTo.trim() || null,
        alertWhatsapp: alertWhatsapp.trim() || null,
        alertEmail: alertEmail.trim() || null,
        templates,
      }),
    onSuccess: (saved) => {
      queryClient.setQueryData(['notification-settings'], saved)
      toast.success(tr('Mensajes guardados', 'Messages saved'))
    },
  })
  const change = (index: number, patch: Partial<TemplateRequest>) =>
    setTemplates((current) => current.map((template, i) => (i === index ? { ...template, ...patch } : template)))

  return (
    <form
      className="stack"
      onSubmit={(event) => {
        event.preventDefault()
        save.mutate()
      }}
    >
      <section className="card">
        <header className="card-header">
          <h2>
            <Mail />
            {tr('Correo', 'Email')}
          </h2>
          <p>{tr('Se envía a los clientes que tienen correo capturado, además del WhatsApp.', 'It is sent to customers with an email on file, besides WhatsApp.')}</p>
        </header>
        <div className="form-grid">
          <label className="check">
            <input type="checkbox" checked={emailEnabled} onChange={(event) => setEmailEnabled(event.target.checked)} />
            {tr('Enviar avisos por correo', 'Send notices by email')}
          </label>
          <Field label={tr('Responder a', 'Reply to')} hint={tr('Adónde llegan las respuestas de los clientes', 'Where customer replies arrive')}>
            <input type="email" value={replyTo} onChange={(event) => setReplyTo(event.target.value)} maxLength={254} placeholder={tr('atencion@tuempresa.mx', 'support@yourcompany.com')} />
          </Field>
        </div>
      </section>

      <section className="card">
        <header className="card-header">
          <h2>
            <BellRing />
            {tr('Alertas fuera del panel', 'Alerts outside the panel')}
          </h2>
          <p>
            {tr(
              'Cada alerta nueva de Monitoreo (retrasos, desvíos, entregas fallidas, revisión del vehículo y avisos de clientes) llega también aquí, con el enlace a la ruta. Déjalos vacíos para verlas solo en el panel.',
              'Each new Monitoring alert (delays, detours, failed deliveries, vehicle check and customer messages) also arrives here, with the link to the route. Leave them empty to see them only in the panel.',
            )}
          </p>
        </header>
        <div className="form-grid">
          <Field label={tr('WhatsApp del despachador', 'Dispatcher’s WhatsApp')} hint={tr('10 dígitos; necesita el WhatsApp conectado', '10 digits; needs WhatsApp connected')}>
            <input
              type="tel"
              value={alertWhatsapp}
              onChange={(event) => setAlertWhatsapp(event.target.value)}
              maxLength={20}
              placeholder="55 1234 5678"
            />
          </Field>
          <Field label={tr('Correo de alertas', 'Alerts email')}>
            <input
              type="email"
              value={alertEmail}
              onChange={(event) => setAlertEmail(event.target.value)}
              maxLength={254}
              placeholder={tr('despacho@tuempresa.mx', 'dispatch@yourcompany.com')}
            />
          </Field>
        </div>
      </section>

      <div className="tabs" role="tablist" aria-label={tr('Idioma de los mensajes', 'Language of the messages')}>
        {settings.languages.map((option) => (
          <button
            key={option}
            type="button"
            role="tab"
            aria-selected={language === option}
            onClick={() => setLanguage(option)}
          >
            <Languages />
            {NOTICE_LANGUAGE[option]}
          </button>
        ))}
      </div>
      <p className="muted">
        {tr(
          'Cada cliente recibe los avisos en el idioma de su ficha. Las alertas al despachador van siempre en español.',
          'Each customer gets notices in the language on their record. Dispatcher alerts always go out in Spanish.',
        )}
      </p>

      {templates.map((template, index) => {
        if (template.language !== language) {
          return null
        }
        const view = settings.templates[index]
        const kind = NOTICE_KIND[template.kind]
        return (
          <section key={`${template.kind}-${template.language}`} className="card">
            <header className="card-header">
              <h2>
                <MessageSquareText />
                {kind.label}
                {!template.enabled && <Badge>{tr('Apagado', 'Off')}</Badge>}
              </h2>
              <p>{kind.hint}</p>
            </header>
            <div className="form-grid">
              <label className="check form-wide">
                <input type="checkbox" checked={template.enabled} onChange={(event) => change(index, { enabled: event.target.checked })} />
                {tr('Enviar este aviso', 'Send this notice')}
              </label>
              <p className="form-section">{tr('WhatsApp: plantilla aprobada en WhatsApp Manager', 'WhatsApp: template approved in WhatsApp Manager')}</p>
              <Field label={tr('Nombre de la plantilla', 'Template name')}>
                <input value={template.whatsappTemplate} onChange={(event) => change(index, { whatsappTemplate: event.target.value })} maxLength={512} />
              </Field>
              <Field label={tr('Idioma', 'Language')} hint={tr('Como en WhatsApp Manager, p. ej. es_MX', 'As in WhatsApp Manager, e.g. en_US')}>
                <input value={template.whatsappLanguage} onChange={(event) => change(index, { whatsappLanguage: event.target.value })} maxLength={16} />
              </Field>
              <div className="field form-wide">
                <span className="field-label">{tr('Variables de la plantilla, en orden', 'Template variables, in order')}</span>
                <div className="chip-row">
                  {view.parameters.map((parameter, position) => (
                    <code key={parameter} className="chip">
                      {`{{${position + 1}}}`} {parameter}
                    </code>
                  ))}
                </div>
              </div>
              <p className="form-section">{tr('Correo', 'Email')}</p>
              <Field label={tr('Asunto', 'Subject')} className="form-wide">
                <input value={template.emailSubject} onChange={(event) => change(index, { emailSubject: event.target.value })} maxLength={200} />
              </Field>
              <Field
                label={tr('Texto', 'Text')}
                className="form-wide"
                hint={`${tr('Variables', 'Variables')}: ${settings.variables.map((variable) => `{${variable}}`).join(' ')}`}
              >
                <textarea rows={5} value={template.emailBody} onChange={(event) => change(index, { emailBody: event.target.value })} maxLength={2000} />
              </Field>
            </div>
          </section>
        )
      })}

      <ErrorMessage error={save.error} />
      <div className="actions sticky-actions">
        <button type="submit" disabled={save.isPending}>
          {save.isPending ? <ButtonSpinner /> : <Save />}
          {tr('Guardar mensajes', 'Save messages')}
        </button>
      </div>
    </form>
  )
}

function CopyField({ label, value }: { label: string; value: string }) {
  const [copied, setCopied] = useState(false)
  useEffect(() => {
    if (!copied) {
      return
    }
    const timer = setTimeout(() => setCopied(false), 2000)
    return () => clearTimeout(timer)
  }, [copied])
  return (
    <Field label={label} className="form-wide">
      <div className="input-group">
        <input readOnly value={value} onFocus={(event) => event.target.select()} />
        <button type="button" className="secondary" onClick={() => void navigator.clipboard?.writeText(value).then(() => setCopied(true))}>
          {copied ? <Check /> : <Copy />}
          {copied ? tr('Copiado', 'Copied') : tr('Copiar', 'Copy')}
        </button>
      </div>
    </Field>
  )
}

function WhatsApp({ channel }: { channel: WhatsAppChannelView | null }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const [phoneNumberId, setPhoneNumberId] = useState(channel?.phoneNumberId ?? '')
  const [displayPhoneNumber, setDisplayPhoneNumber] = useState(channel?.displayPhoneNumber ?? '')
  const [accessToken, setAccessToken] = useState('')
  const [appSecret, setAppSecret] = useState('')
  const [enabled, setEnabled] = useState(channel?.enabled ?? true)
  const [confirming, setConfirming] = useState(false)
  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['notification-settings'] })
  const connect = useMutation({
    mutationFn: () =>
      notifications.connectWhatsApp({
        phoneNumberId: phoneNumberId.trim(),
        displayPhoneNumber: displayPhoneNumber.trim() || null,
        accessToken: accessToken.trim() || null,
        appSecret: appSecret.trim() || null,
        enabled,
      }),
    onSuccess: () => {
      setAccessToken('')
      setAppSecret('')
      toast.success(channel ? tr('Número actualizado', 'Number updated') : tr('Número conectado', 'Number connected'))
      refresh()
    },
  })
  const disconnect = useMutation({
    mutationFn: notifications.disconnectWhatsApp,
    onSuccess: () => {
      setConfirming(false)
      toast.success(tr('Número desconectado', 'Number disconnected'))
      refresh()
    },
  })
  return (
    <div className="grid-main">
      <form
        className="card stack"
        onSubmit={(event) => {
          event.preventDefault()
          connect.mutate()
        }}
      >
        <header className="card-header">
          <h2>
            <MessageCircle />
            {tr('Número de WhatsApp Business', 'WhatsApp Business number')}
            {channel ? (
              <Badge tone={channel.enabled ? 'success' : 'neutral'}>{channel.enabled ? tr('Conectado', 'Connected') : tr('Pausado', 'Paused')}</Badge>
            ) : (
              <Badge>{tr('Sin conectar', 'Not connected')}</Badge>
            )}
          </h2>
          <p>{tr('Los datos están en Meta for Developers → tu app → WhatsApp → Configuración de la API.', 'The details are in Meta for Developers → your app → WhatsApp → API Setup.')}</p>
        </header>
        <div className="form-grid">
          <Field label={tr('Identificador del número', 'Phone number ID')} hint={tr('Phone number ID, solo dígitos', 'Phone number ID, digits only')}>
            <input inputMode="numeric" value={phoneNumberId} onChange={(event) => setPhoneNumberId(event.target.value)} maxLength={30} required />
          </Field>
          <Field label={tr('Número visible', 'Display number')} hint={tr('Opcional, p. ej. +52 55 1234 5678', 'Optional, e.g. +52 55 1234 5678')}>
            <input value={displayPhoneNumber} onChange={(event) => setDisplayPhoneNumber(event.target.value)} maxLength={32} />
          </Field>
          <Field label={tr('Token de acceso', 'Access token')} hint={channel ? tr('Vacío conserva el guardado', 'Empty keeps the saved one') : tr('Token permanente de un usuario del sistema', 'Permanent token of a system user')}>
            <input type="password" autoComplete="off" value={accessToken} onChange={(event) => setAccessToken(event.target.value)} maxLength={2048} required={!channel} />
          </Field>
          <Field label={tr('Clave secreta de la app', 'App secret')} hint={channel ? tr('Vacío conserva la guardada', 'Empty keeps the saved one') : tr('App secret, para verificar a Meta', 'App secret, to verify Meta')}>
            <input type="password" autoComplete="off" value={appSecret} onChange={(event) => setAppSecret(event.target.value)} maxLength={256} required={!channel} />
          </Field>
          <label className="check form-wide">
            <input type="checkbox" checked={enabled} onChange={(event) => setEnabled(event.target.checked)} />
            {tr('Enviar avisos por este número', 'Send notices from this number')}
          </label>
        </div>
        <ErrorMessage error={connect.error} />
        <div className="actions">
          {channel && (
            <button type="button" className="secondary danger" onClick={() => setConfirming(true)}>
              <Unplug />
              {tr('Desconectar', 'Disconnect')}
            </button>
          )}
          <button type="submit" disabled={connect.isPending}>
            {connect.isPending ? <ButtonSpinner /> : <PlugZap />}
            {channel ? tr('Guardar cambios', 'Save changes') : tr('Conectar número', 'Connect number')}
          </button>
        </div>
      </form>

      <section className="card stack">
        <header className="card-header">
          <h2>
            <Link2 />
            {tr('Webhook de Meta', 'Meta webhook')}
          </h2>
          <p>{tr('Para ver en el historial si cada aviso se entregó y se leyó.', 'To see in the history whether each notice was delivered and read.')}</p>
        </header>
        {channel ? (
          <div className="form-grid">
            <CopyField label={tr('URL de devolución de llamada', 'Callback URL')} value={channel.webhookUrl} />
            <CopyField label={tr('Token de verificación', 'Verify token')} value={channel.verifyToken} />
            <ol className="steps form-wide">
              <li>{tr('En tu app de Meta, abre WhatsApp → Configuración → Webhook y pega estos dos valores.', 'In your Meta app, open WhatsApp → Configuration → Webhook and paste these two values.')}</li>
              <li>
                {tr('Suscríbete al campo', 'Subscribe to the')} <code>messages</code>
                {tr('.', ' field.')}
              </li>
              <li>
                {tr(
                  'En WhatsApp Manager crea y envía a aprobación las plantillas de la pestaña Plantillas (categoría Utilidad), con sus variables en el mismo orden.',
                  'In WhatsApp Manager create the templates from the Templates tab and submit them for approval (Utility category), with their variables in the same order.',
                )}
              </li>
            </ol>
          </div>
        ) : (
          <Empty icon={Link2}>{tr('Conecta el número para obtener la URL y el token del webhook.', 'Connect the number to get the webhook URL and token.')}</Empty>
        )}
      </section>

      {confirming && (
        <Modal title={tr('Desconectar WhatsApp', 'Disconnect WhatsApp')} icon={Unplug} tone="danger" onClose={() => setConfirming(false)}>
          <div className="stack">
            <p className="muted">
              {tr(
                'Los clientes dejan de recibir avisos por WhatsApp y la URL del webhook deja de funcionar. Para volver a conectar se generan una URL y un token nuevos.',
                'Customers stop getting WhatsApp notices and the webhook URL stops working. Connecting again generates a new URL and token.',
              )}
            </p>
            <ErrorMessage error={disconnect.error} />
            <div className="actions">
              <button type="button" className="secondary" onClick={() => setConfirming(false)}>
                {tr('Volver', 'Back')}
              </button>
              <button type="button" className="danger" disabled={disconnect.isPending} onClick={() => disconnect.mutate()}>
                {disconnect.isPending && <ButtonSpinner />}
                {tr('Desconectar', 'Disconnect')}
              </button>
            </div>
          </div>
        </Modal>
      )}
    </div>
  )
}
