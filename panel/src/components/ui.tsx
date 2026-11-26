import { CalendarDays, ChevronLeft, ChevronRight, Inbox, X, type LucideIcon } from 'lucide-react'
import { useEffect, useRef, type ReactNode } from 'react'
import { Link } from 'react-router'
import { ApiError } from '../api/http'
import { addDays, today } from '../lib/format'
import { DateInput } from './pickers'
import { locale, tr } from '../lib/i18n'

/** An API error as people should read it: the server's detail, each invalid field, and the trace id. */
export function ErrorMessage({ error }: { error: unknown }) {
  if (!error) {
    return null
  }
  const apiError = error instanceof ApiError ? error : null
  return (
    <div className="alert alert-error" role="alert">
      <strong>{apiError ? messageOf(apiError) : tr('No se pudo completar la operación.', 'The operation could not be completed.')}</strong>
      {apiError && apiError.violations.length > 0 && (
        <ul>
          {apiError.violations.map((violation) => (
            <li key={violation.field}>
              <code>{violation.field}</code>: {violation.message}
            </li>
          ))}
        </ul>
      )}
      {apiError?.correlationId && (
        <small>
          {tr('Referencia:', 'Reference:')} {apiError.correlationId}
        </small>
      )}
      {!apiError && error instanceof Error && <small>{error.message}</small>}
    </div>
  )
}

// The API answers in English; the codes people hit most get a sentence in the panel's language
const MESSAGES: Record<string, string> = {
  INVALID_CREDENTIALS: tr('Correo o contraseña incorrectos.', 'Wrong email or password.'),
  VALIDATION_FAILED: tr('Revisa los datos marcados.', 'Check the highlighted fields.'),
  PLAN_STATE: tr('El escenario no está en un estado que permita esta acción.', 'The scenario is not in a state that allows this action.'),
  PLAN_FOR_ALL_DEPOTS: tr(
    'El día ya tiene publicado un plan de todos los almacenes. Publica otro de todos los almacenes encima, o retíralo antes de planear almacén por almacén.',
    'The day already has a plan for all depots published. Publish another one for all depots over it, or withdraw it before planning depot by depot.',
  ),
  ORDERS_ON_ANOTHER_PLAN: tr(
    'Algunos pedidos de este plan ya van en el plan publicado de otro almacén. Actualiza el escenario para que los deje fuera.',
    'Some orders of this plan already go in another depot’s published plan. Update the scenario to leave them out.',
  ),
  ORDER_STATE: tr('Algún pedido cambió desde que se creó el escenario.', 'An order changed since the scenario was created.'),
  TERMS_NOT_ACCEPTED: tr('Hay que aceptar los términos del servicio.', 'The terms of service must be accepted.'),
  ACCESS_DENIED: tr('Tu rol no permite esta acción.', 'Your role does not allow this action.'),
  INVALID_DATE_RANGE: tr('Elige un rango de hasta 31 días que no termine antes de empezar.', 'Choose a range of up to 31 days that does not end before it starts.'),
  LICENSE_EXPIRED: tr(
    'La licencia del chofer está vencida para ese día; actualiza su vigencia en Flota.',
    'The driver’s license is expired for that day; update its expiry in Fleet.',
  ),
}

// Said in full: the API's own wording adds nothing the person can act on
const COMPLETE: Record<string, string> = {
  INVALID_CHARACTER: tr(
    'El texto tiene un carácter no válido; bórralo y vuelve a escribirlo.',
    'The text has an invalid character; delete it and type it again.',
  ),
  INVALID_RESET_LINK: tr(
    'El enlace ya no sirve: se usó, venció o se pidió otro más nuevo. Pide uno nuevo.',
    'The link no longer works: it was used, it expired or a newer one was requested. Ask for a new one.',
  ),
  WEAK_PASSWORD: tr(
    'Elige una contraseña más segura: de 12 caracteres o más, variados y sin tu correo.',
    'Choose a stronger password: 12 characters or more, varied and without your email.',
  ),
  ACCOUNT_LOCKED: tr(
    'La cuenta está bloqueada por varios intentos fallidos; espera unos minutos o cambia tu contraseña.',
    'The account is locked after several failed attempts; wait a few minutes or change your password.',
  ),
  INVALID_INVITATION: tr(
    'La invitación ya no es válida; pide una nueva a quien te invitó.',
    'The invitation is no longer valid; ask whoever invited you for a new one.',
  ),
  MEMBER_ACTION_NOT_ALLOWED: tr('Tu rol no permite hacer ese cambio en el equipo.', 'Your role does not allow that change to the team.'),
  EMAIL_ALREADY_REGISTERED: tr('Ese correo ya tiene una cuenta.', 'That email already has an account.'),
  PLANNER_BUSY: tr('El optimizador está ocupado; intenta de nuevo en un minuto.', 'The optimizer is busy; try again in a minute.'),
  TERRITORY_SOLVER_BUSY: tr(
    'El optimizador de territorios está trazando otro plan; intenta de nuevo en unos minutos.',
    'The territory optimizer is drawing another plan; try again in a few minutes.',
  ),
  ORDER_SHARES_STOP: tr(
    'Este pedido va en la misma parada que otros. Cancela la parada desde Monitoreo, o que el chofer lo marque como rechazado al entregar.',
    'This order shares its stop with others. Cancel the stop from Monitoring, or have the driver mark it as rejected at delivery.',
  ),
}

export function messageOf(error: ApiError): string {
  const complete = COMPLETE[error.code]
  if (complete) {
    return complete
  }
  const known = MESSAGES[error.code]
  return known ? `${known} ${error.message !== known ? `(${error.message})` : ''}`.trim() : error.message
}

export type Tone = 'neutral' | 'info' | 'success' | 'warning' | 'danger'

export function Modal({
  title,
  description,
  icon: Icon,
  tone,
  onClose,
  children,
  wide = false,
}: {
  title: string
  description?: ReactNode
  icon?: LucideIcon
  tone?: Exclude<Tone, 'neutral' | 'info'>
  onClose: () => void
  children: ReactNode
  wide?: boolean
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => element?.close()
  }, [])
  return (
    <dialog
      ref={dialog}
      className={wide ? 'modal modal-wide' : 'modal'}
      onCancel={(event) => {
        event.preventDefault()
        onClose()
      }}
      aria-labelledby="modal-title"
    >
      <header className="modal-header">
        <div className="modal-title">
          {Icon && (
            <span className={tone ? `modal-icon ${tone}` : 'modal-icon'}>
              <Icon />
            </span>
          )}
          <div>
            <h2 id="modal-title">{title}</h2>
            {description && <p>{description}</p>}
          </div>
        </div>
        <button type="button" className="icon-button" onClick={onClose} aria-label={tr('Cerrar', 'Close')}>
          <X />
        </button>
      </header>
      <div className="modal-body">{children}</div>
    </dialog>
  )
}

export function Field({
  label,
  error,
  hint,
  className,
  children,
}: {
  label: string
  error?: string
  hint?: string
  className?: string
  children: ReactNode
}) {
  return (
    <label className={`field${error ? ' field-invalid' : ''}${className ? ` ${className}` : ''}`}>
      <span className="field-label">{label}</span>
      {children}
      {error ? <span className="field-error">{error}</span> : hint && <span className="field-hint">{hint}</span>}
    </label>
  )
}

/** Pages around the current one, with ellipses where the run is cut: 1 … 4 5 [6] 7 8 … 20 */
function pageWindow(page: number, pages: number): (number | null)[] {
  if (pages <= 7) {
    return Array.from({ length: pages }, (_, index) => index)
  }
  const around = [page - 1, page, page + 1].filter((value) => value > 0 && value < pages - 1)
  const result: (number | null)[] = [0]
  if (around[0] > 1) {
    result.push(null)
  }
  result.push(...around)
  if (around[around.length - 1] < pages - 2) {
    result.push(null)
  }
  result.push(pages - 1)
  return result
}

export function Pager({
  page,
  size,
  total,
  onPage,
}: {
  page: number
  size: number
  total: number
  onPage: (page: number) => void
}) {
  const pages = Math.max(1, Math.ceil(total / size))
  const from = total === 0 ? 0 : page * size + 1
  const to = Math.min(total, (page + 1) * size)
  return (
    <nav className="pager" aria-label={tr('Páginas', 'Pages')}>
      <span>
        {tr('Mostrando', 'Showing')} <strong className="num">{from.toLocaleString(locale)}</strong>–
        <strong className="num">{to.toLocaleString(locale)}</strong> {tr('de', 'of')}{' '}
        <strong className="num">{total.toLocaleString(locale)}</strong>
      </span>
      {pages > 1 && (
        <span className="pager-pages">
          <button
            type="button"
            className="secondary sm"
            disabled={page === 0}
            onClick={() => onPage(page - 1)}
            aria-label={tr('Página anterior', 'Previous page')}
          >
            <ChevronLeft />
          </button>
          {pageWindow(page, pages).map((value, index) =>
            value === null ? (
              <span key={`gap-${index}`} className="muted">
                …
              </span>
            ) : (
              <button
                key={value}
                type="button"
                className="ghost sm"
                aria-current={value === page ? 'page' : undefined}
                onClick={() => onPage(value)}
              >
                {value + 1}
              </button>
            ),
          )}
          <button
            type="button"
            className="secondary sm"
            disabled={page + 1 >= pages}
            onClick={() => onPage(page + 1)}
            aria-label={tr('Página siguiente', 'Next page')}
          >
            <ChevronRight />
          </button>
        </span>
      )}
    </nav>
  )
}

export function Badge({
  tone = 'neutral',
  plain = false,
  live = false,
  title,
  children,
}: {
  tone?: Tone
  plain?: boolean
  live?: boolean
  /** Shown on hover: what the badge means in a full sentence */
  title?: string
  children: ReactNode
}) {
  return (
    <span className={`badge badge-${tone}${plain ? ' plain' : ''}${live ? ' live' : ''}`} title={title}>
      {children}
    </span>
  )
}

/** A short note where a list would be: "nothing here yet" with an icon. */
export function Empty({ children, icon = Inbox }: { children: ReactNode; icon?: LucideIcon }) {
  return (
    <EmptyState icon={icon} compact>
      {children}
    </EmptyState>
  )
}

export function EmptyState({
  icon: Icon = Inbox,
  title,
  children,
  action,
  compact = false,
  tone,
}: {
  icon?: LucideIcon
  title?: string
  children?: ReactNode
  action?: ReactNode
  compact?: boolean
  tone?: 'success'
}) {
  return (
    <div className={`empty-state${compact ? ' compact' : ''}${tone ? ` ${tone}` : ''}`}>
      <span className="empty-icon">
        <Icon />
      </span>
      {title && <strong>{title}</strong>}
      {children && <p>{children}</p>}
      {action && <div className="actions">{action}</div>}
    </div>
  )
}

export function Spinner({ label = tr('Cargando…', 'Loading…'), fullscreen = false }: { label?: string; fullscreen?: boolean }) {
  return (
    <div className={fullscreen ? 'loading fullscreen' : 'loading'} role="status">
      <span className="spinner" aria-hidden />
      <span>{label}</span>
    </div>
  )
}

/** The small spinner that replaces a button's icon while its action runs. */
export function ButtonSpinner() {
  return <span className="button-spinner" aria-hidden />
}

export function Skeleton({ width = '100%', height = 12 }: { width?: number | string; height?: number }) {
  return <span className="skeleton" style={{ width, height }} aria-hidden />
}

export function PageHeader({
  eyebrow,
  title,
  description,
  actions,
  children,
}: {
  eyebrow?: ReactNode
  title: ReactNode
  description?: ReactNode
  actions?: ReactNode
  children?: ReactNode
}) {
  return (
    <header className="page-header">
      <div>
        {eyebrow && <p className="page-eyebrow">{eyebrow}</p>}
        <h1>{title}</h1>
        {description && <p className="page-description">{description}</p>}
        {children}
      </div>
      {actions && <div className="actions">{actions}</div>}
    </header>
  )
}

export function StatCard({
  label,
  value,
  unit,
  icon: Icon,
  tone,
  foot,
  meter,
  delay = 0,
  to,
}: {
  label: string
  value: ReactNode
  unit?: ReactNode
  icon: LucideIcon
  tone?: Exclude<Tone, 'neutral'>
  foot?: ReactNode
  meter?: { value: number; max: number; tone?: Exclude<Tone, 'neutral' | 'info'> }
  delay?: number
  /** Where the whole card leads, such as the list behind its number */
  to?: string
}) {
  const content = (
    <>
      <div className="stat-head">
        <span className="stat-label">{label}</span>
        <span className={tone ? `stat-icon ${tone}` : 'stat-icon'}>
          <Icon />
        </span>
      </div>
      <div className="stat-value">
        {value}
        {unit && <small>{unit}</small>}
      </div>
      {meter && <Meter value={meter.value} max={meter.max} tone={meter.tone} />}
      {foot && (
        <div className="stat-foot">
          {foot}
          {to && <ChevronRight className="stat-go" aria-hidden />}
        </div>
      )}
    </>
  )
  return to ? (
    <Link to={to} className="stat stat-link" style={{ animationDelay: `${delay}ms` }}>
      {content}
    </Link>
  ) : (
    <div className="stat" style={{ animationDelay: `${delay}ms` }}>
      {content}
    </div>
  )
}

/**
 * One figure of a KPI strip ({@code <dl className="kpis">}). With {@code onOpen} the whole tile is a button that takes
 * the dispatcher to what the number is about, such as the rules a plan breaks.
 */
export function KpiTile({
  label,
  icon: Icon,
  value,
  status,
  valueClassName,
  onOpen,
  openLabel,
}: {
  label: string
  icon: LucideIcon
  value: ReactNode
  /** ok paints the tile green and bad red, for a yes-or-no figure */
  status?: 'ok' | 'bad'
  valueClassName?: string
  onOpen?: () => void
  /** What opening it shows, for screen readers: "ver las reglas que se rompen" */
  openLabel?: string
}) {
  const className = ['kpi', status, onOpen && 'clickable'].filter(Boolean).join(' ')
  return (
    <div className={className}>
      <dt>
        <Icon />
        {label}
        {onOpen && <ChevronRight className="kpi-go" aria-hidden />}
      </dt>
      <dd className={valueClassName}>{value}</dd>
      {onOpen && (
        <button
          type="button"
          className="kpi-hit"
          onClick={onOpen}
          aria-label={`${label}: ${openLabel ?? tr('ver detalle', 'see detail')}`}
        />
      )}
    </div>
  )
}

export function Meter({
  value,
  max,
  tone,
  label,
}: {
  value: number
  max: number
  tone?: Exclude<Tone, 'neutral' | 'info'>
  label?: string
}) {
  const percent = max > 0 ? Math.min(100, Math.max(0, (value / max) * 100)) : 0
  return (
    <div
      className={tone ? `meter ${tone}` : 'meter'}
      role="progressbar"
      aria-valuemin={0}
      aria-valuemax={max}
      aria-valuenow={value}
      aria-label={label}
    >
      <span style={{ width: `${percent}%` }} />
    </div>
  )
}

/** Previous day, a calendar, next day and a jump back to today. */
export function DateNav({
  value,
  onChange,
  label = tr('Día', 'Day'),
  todayValue = today(),
}: {
  value: string
  onChange: (date: string) => void
  label?: string
  todayValue?: string
}) {
  return (
    <div className="date-nav-wrap">
      <div className="date-nav" role="group" aria-label={label}>
        <button type="button" onClick={() => onChange(addDays(value, -1))} aria-label={tr('Día anterior', 'Previous day')} title={tr('Día anterior', 'Previous day')}>
          <ChevronLeft />
        </button>
        <DateInput value={value} onChange={(next) => next && onChange(next)} className="date-nav-day" />
        <button type="button" onClick={() => onChange(addDays(value, 1))} aria-label={tr('Día siguiente', 'Next day')} title={tr('Día siguiente', 'Next day')}>
          <ChevronRight />
        </button>
      </div>
      <button
        type="button"
        className="secondary date-today"
        disabled={value === todayValue}
        onClick={() => onChange(todayValue)}
        title={tr('Ir a hoy', 'Go to today')}
      >
        <CalendarDays />
        {tr('Hoy', 'Today')}
      </button>
    </div>
  )
}
