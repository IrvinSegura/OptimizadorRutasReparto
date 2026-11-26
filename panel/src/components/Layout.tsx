import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import {
  Check,
  ChevronRight,
  ArrowLeftRight,
  Building2,
  ChevronsUpDown,
  FileCheck2,
  Keyboard,
  LogOut,
  Menu,
  Monitor,
  Moon,
  PanelLeftClose,
  PanelLeftOpen,
  Sun,
} from 'lucide-react'
import { Suspense, useCallback, useEffect, useRef, useState } from 'react'
import { NavLink, Outlet, useLocation, useNavigate } from 'react-router'
import { auth, dispatch } from '../api/endpoints'
import { useOrganization, useProfile, useSession } from '../api/session'
import { today } from '../lib/format'
import { language, LANGUAGES, locale, setLanguage, tr } from '../lib/i18n'
import { ROLES, canAdminister } from '../lib/labels'
import { DEFAULT_DAYS, defaultRange, useInbox } from '../messages/inbox'
import { useTheme, type ThemePreference } from '../lib/theme'
import { CommandPalette } from './CommandPalette'
import { ErrorBoundary } from './ErrorBoundary'
import { sectionOf, sectionsFor } from './navigation'
import { NotificationBell } from './NotificationBell'
import { ButtonSpinner, ErrorMessage, Spinner } from './ui'

const COLLAPSED_KEY = 'panel.sidebar.collapsed'

function initialsOf(name: string | undefined): string {
  if (!name) {
    return '·'
  }
  const parts = name.trim().split(/\s+/)
  return ((parts[0]?.[0] ?? '') + (parts.length > 1 ? (parts[parts.length - 1][0] ?? '') : '')).toUpperCase()
}

function readCollapsed(): boolean {
  try {
    return localStorage.getItem(COLLAPSED_KEY) === '1'
  } catch {
    return false
  }
}

export function Layout() {
  const profile = useProfile()
  const sections = sectionsFor(canAdminister(useSession().role))
  const location = useLocation()
  const [collapsed, setCollapsed] = useState(readCollapsed)
  const [mobileOpen, setMobileOpen] = useState(false)
  const [paletteOpen, setPaletteOpen] = useState(false)
  const openPalette = useCallback(() => setPaletteOpen(true), [])
  const closePalette = useCallback(() => setPaletteOpen(false), [])

  // Open incidents of today light up Monitoring in the sidebar; Monitoring shares this cache entry
  const date = today()
  const incidents = useQuery({
    queryKey: ['incidents', date],
    queryFn: () => dispatch.incidents(date, 'OPEN'),
    staleTime: 60_000,
    refetchInterval: 120_000,
    enabled: Boolean(profile.data?.termsAccepted),
  })

  // What waits on the office in the last week lights up Messages; the page shares these cache entries
  const week = defaultRange(date)
  const inbox = useInbox(week.from, week.to, Boolean(profile.data?.termsAccepted))

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault()
        setPaletteOpen((open) => !open)
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [])

  // A tap on a link closes the drawer on phones
  useEffect(() => {
    setMobileOpen(false)
    setPaletteOpen(false)
  }, [location.pathname])

  const toggleCollapsed = () => {
    setCollapsed((value) => {
      try {
        localStorage.setItem(COLLAPSED_KEY, value ? '0' : '1')
      } catch {
        // Not remembering the choice is fine
      }
      return !value
    })
  }

  if (profile.isPending) {
    return <Spinner fullscreen label={tr('Preparando tu panel…', 'Getting your panel ready…')} />
  }
  if (profile.data && !profile.data.termsAccepted) {
    return <TermsGate version={profile.data.termsVersion} />
  }

  const openIncidents = incidents.data?.length ?? 0
  const groups = [...new Set(sections.map((section) => section.group))]
  const current = sectionOf(location.pathname)

  return (
    <div className={`shell${collapsed ? ' collapsed' : ''}${mobileOpen ? ' mobile-open' : ''}`}>
      <aside className="sidebar" aria-label={tr('Navegación principal', 'Main navigation')}>
        <div className="sidebar-head">
          <NavLink to="/inicio" className="sidebar-brand" title={tr('Planeador de rutas', 'Route planner')}>
            <img src="/favicon.svg" alt="" width={30} height={30} />
            <span className="sidebar-brand-text">
              <strong>{tr('Planeador de rutas', 'Route planner')}</strong>
              <OrganizationName />
            </span>
          </NavLink>
          <button
            type="button"
            className="sidebar-toggle desktop-only"
            onClick={toggleCollapsed}
            aria-label={collapsed ? tr('Expandir menú', 'Expand menu') : tr('Contraer menú', 'Collapse menu')}
            title={collapsed ? tr('Expandir menú', 'Expand menu') : tr('Contraer menú', 'Collapse menu')}
          >
            {collapsed ? <PanelLeftOpen /> : <PanelLeftClose />}
          </button>
        </div>
        <nav className="sidebar-nav">
          {groups.map((group) => (
            <div key={group} className="nav-group">
              <span className="nav-group-label">{group}</span>
              {sections
                .filter((section) => section.group === group)
                .map((section) => {
                  const Icon = section.icon
                  const badge =
                    section.to === '/monitoreo' && openIncidents > 0
                      ? {
                          count: openIncidents,
                          title: tr(
                            `${openIncidents} incidente(s) abiertos hoy`,
                            `${openIncidents} open incident(s) today`,
                          ),
                        }
                      : section.to === '/mensajes' && inbox.pending > 0
                        ? {
                            count: inbox.pending,
                            title: tr(
                              `${inbox.pending} mensaje(s) sin responder en los últimos ${DEFAULT_DAYS} días`,
                              `${inbox.pending} unanswered message(s) in the last ${DEFAULT_DAYS} days`,
                            ),
                          }
                        : null
                  return (
                    <NavLink
                      key={section.to}
                      to={section.to}
                      className="nav-link"
                      title={collapsed ? section.label : undefined}
                    >
                      <Icon />
                      <span className="nav-text">{section.label}</span>
                      {badge !== null && (
                        <span className="nav-badge" title={badge.title}>
                          {badge.count}
                        </span>
                      )}
                    </NavLink>
                  )
                })}
            </div>
          ))}
        </nav>
        <div className="sidebar-footer">
          <UserMenu onSearch={openPalette} placement="sidebar" />
        </div>
      </aside>
      {mobileOpen && <div className="scrim" onClick={() => setMobileOpen(false)} aria-hidden />}

      <div className="main">
        <header className="topbar">
          <div className="topbar-start">
            <button
              type="button"
              className="icon-button mobile-only"
              onClick={() => setMobileOpen(true)}
              aria-label={tr('Abrir menú', 'Open menu')}
            >
              <Menu />
            </button>
            <nav className="topbar-crumbs" aria-label={tr('Ubicación', 'Location')}>
              <span className="desktop-only">Panel</span>
              <ChevronRight className="desktop-only" />
              <strong>{current?.label ?? 'Panel'}</strong>
            </nav>
          </div>
          <CommandPalette open={paletteOpen} onOpen={openPalette} onClose={closePalette} />
          <div className="topbar-end">
            <Clock />
            <span className="topbar-divider desktop-only" />
            <NotificationBell enabled={Boolean(profile.data?.termsAccepted)} />
            <UserMenu onSearch={openPalette} />
          </div>
        </header>
        <main className="content">
          {/* A new screen gets a fresh boundary, so one crash does not stick to the rest */}
          <ErrorBoundary key={location.pathname}>
            <Suspense fallback={<Spinner />}>
              <Outlet />
            </Suspense>
          </ErrorBoundary>
        </main>
      </div>
    </div>
  )
}

function OrganizationName() {
  const organization = useOrganization()
  return <small>{organization?.name ?? ' '}</small>
}

/** The dispatcher works against the clock: the time and day stay in view. */
function Clock() {
  const [now, setNow] = useState(() => new Date())
  useEffect(() => {
    const timer = setInterval(() => setNow(new Date()), 15_000)
    return () => clearInterval(timer)
  }, [])
  return (
    <div className="topbar-clock" aria-hidden>
      <strong>
        {now.toLocaleTimeString(locale, {
          hour: '2-digit',
          minute: '2-digit',
        })}
      </strong>
      <small className="capitalize">
        {now.toLocaleDateString(locale, {
          weekday: 'short',
          day: 'numeric',
          month: 'short',
        })}
      </small>
    </div>
  )
}

const THEMES: { value: ThemePreference; label: string; icon: typeof Sun }[] = [
  { value: 'light', label: tr('Claro', 'Light'), icon: Sun },
  { value: 'dark', label: tr('Oscuro', 'Dark'), icon: Moon },
  { value: 'system', label: tr('Sistema', 'System'), icon: Monitor },
]

/**
 * The account: who is signed in, the theme, quick search and sign-out. In the top bar it opens downward; at the foot of
 * the sidebar, upward and beside it.
 */
function UserMenu({ onSearch, placement = 'topbar' }: { onSearch: () => void; placement?: 'topbar' | 'sidebar' }) {
  const session = useSession()
  const profile = useProfile()
  const organization = useOrganization()
  const { preference, setPreference } = useTheme()
  const [open, setOpen] = useState(false)
  const root = useRef<HTMLDivElement>(null)
  const logout = useMutation({ mutationFn: auth.logout })
  const queryClient = useQueryClient()
  const navigate = useNavigate()
  // Only operators in more than one organization see where else they can go
  const memberships = useQuery({
    queryKey: ['me', 'organizations', session.userId],
    queryFn: auth.organizations,
    staleTime: 5 * 60_000,
  })
  const others = (memberships.data ?? []).filter((item) => item.organizationId !== session.organizationId)
  const switchTo = useMutation({
    mutationFn: auth.switchOrganization,
    onSuccess: () => {
      // Everything cached belongs to the organization just left
      queryClient.clear()
      setOpen(false)
      navigate('/inicio', { replace: true })
    },
  })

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

  const name = profile.data?.displayName
  const side = placement === 'sidebar'
  return (
    <div className={side ? 'menu menu-side' : 'menu'} ref={root}>
      <button
        type="button"
        className={side ? 'avatar-button sidebar-account' : 'avatar-button'}
        aria-haspopup="menu"
        aria-expanded={open}
        aria-label={side ? `${tr('Tu cuenta', 'Your account')}: ${name ?? ''}` : undefined}
        title={side ? `${name ?? ''} · ${ROLES[session.role]}` : undefined}
        onClick={() => setOpen((value) => !value)}
      >
        <span className="avatar">{initialsOf(name)}</span>
        <span className="account-name">
          <strong>{name}</strong>
          <small>{ROLES[session.role]}</small>
        </span>
        {side && <ChevronsUpDown className="sidebar-account-icon" aria-hidden />}
      </button>
      {open && (
        <div className={side ? 'menu-panel menu-panel-side' : 'menu-panel'} role="menu">
          <div className="menu-header">
            <span className="avatar">{initialsOf(name)}</span>
            <div className="grow">
              <strong>{name}</strong>
              <small>{profile.data?.email}</small>
              <small>
                {organization?.name} · {ROLES[session.role]}
              </small>
            </div>
          </div>
          <div className="menu-label">{tr('Apariencia', 'Appearance')}</div>
          <div className="segmented" role="group" aria-label={tr('Tema', 'Theme')}>
            {THEMES.map((theme) => {
              const Icon = theme.icon
              return (
                <button
                  key={theme.value}
                  type="button"
                  aria-pressed={preference === theme.value}
                  onClick={() => setPreference(theme.value)}
                >
                  <Icon />
                  {theme.label}
                </button>
              )
            })}
          </div>
          <div className="menu-label">{tr('Idioma', 'Language')}</div>
          <div className="segmented" role="group" aria-label={tr('Idioma', 'Language')}>
            {LANGUAGES.map((option) => (
              <button
                key={option.value}
                type="button"
                lang={option.value}
                aria-pressed={language === option.value}
                onClick={() => setLanguage(option.value)}
              >
                {option.label}
              </button>
            ))}
          </div>
          <div className="menu-separator" />
          <button
            type="button"
            className="menu-item"
            role="menuitem"
            onClick={() => {
              setOpen(false)
              onSearch()
            }}
          >
            <Keyboard />
            {tr('Búsqueda rápida', 'Quick search')}
            <kbd style={{ marginLeft: 'auto' }}>Ctrl K</kbd>
          </button>
          {others.length > 0 && (
            <>
              <div className="menu-separator" />
              <div className="menu-label">{tr('Cambiar de empresa', 'Switch company')}</div>
              {others.map((item) => (
                <button
                  key={item.organizationId}
                  type="button"
                  className="menu-item"
                  role="menuitem"
                  disabled={switchTo.isPending}
                  onClick={() => switchTo.mutate(item.organizationId)}
                >
                  {switchTo.isPending && switchTo.variables === item.organizationId ? <ButtonSpinner /> : <Building2 />}
                  <span className="grow">
                    {item.organizationName}
                    <small className="muted"> · {ROLES[item.role]}</small>
                  </span>
                  <ArrowLeftRight />
                </button>
              ))}
              <ErrorMessage error={switchTo.error} />
            </>
          )}
          <div className="menu-separator" />
          <button
            type="button"
            className="menu-item danger"
            role="menuitem"
            disabled={logout.isPending}
            onClick={() => logout.mutate()}
          >
            {logout.isPending ? <ButtonSpinner /> : <LogOut />}
            {tr('Cerrar sesión', 'Sign out')}
          </button>
        </div>
      )}
    </div>
  )
}

/** The terms in force changed (or were never accepted): nothing else works until they are. */
function TermsGate({ version }: { version: string }) {
  const queryClient = useQueryClient()
  const accept = useMutation({
    mutationFn: () => auth.acceptTerms(version),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: ['me'] }),
  })
  return (
    <div className="centered">
      <section className="card narrow">
        <span className="stat-icon">
          <FileCheck2 />
        </span>
        <div className="stack-tight">
          <h1>{tr('Términos del servicio', 'Terms of service')}</h1>
          <p className="muted">
            {tr('Los términos del servicio cambiaron', 'The terms of service changed')} (
            {tr('versión', 'version')} <strong>{version}</strong>).{' '}
            {tr('Para seguir usando el panel hay que aceptarlos.', 'Accept them to keep using the panel.')}
          </p>
        </div>
        <ErrorMessage error={accept.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={() => void auth.logout()}>
            {tr('Salir', 'Leave')}
          </button>
          <button type="button" disabled={accept.isPending} onClick={() => accept.mutate()}>
            {accept.isPending ? <ButtonSpinner /> : <Check />}
            {tr('Acepto los términos', 'I accept the terms')}
          </button>
        </div>
      </section>
    </div>
  )
}
