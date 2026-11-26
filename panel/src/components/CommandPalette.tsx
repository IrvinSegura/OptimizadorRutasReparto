import { ArrowDown, ArrowUp, CornerDownLeft, LogOut, Monitor, Moon, Search, Sun, type LucideIcon } from 'lucide-react'
import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from 'react'
import { useNavigate } from 'react-router'
import { auth } from '../api/endpoints'
import { useTheme } from '../lib/theme'
import { useSession } from '../api/session'
import { canAdminister } from '../lib/labels'
import { REVIEW_SECTION, SECTIONS, sectionsFor } from './navigation'
import { tr } from '../lib/i18n'
import './command-palette.css'

interface Command {
  id: string
  group: string
  label: string
  hint?: string
  icon: LucideIcon
  keywords?: string
  run: () => void
}

// Accents should not matter when searching: "planificacion" finds "Planificación"
function normalize(text: string): string {
  return text.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase()
}

/**
 * The top bar's search: jump to any screen, open a common task or switch the theme. Typing in it (or Ctrl+K / ⌘K)
 * opens the results right below the field; Esc or a click elsewhere closes them. On phones it is an icon that opens
 * the field and its results under the top bar.
 */
export function CommandPalette({ open, onOpen, onClose }: { open: boolean; onOpen: () => void; onClose: () => void }) {
  const box = useRef<HTMLDivElement>(null)
  const input = useRef<HTMLInputElement>(null)
  const list = useRef<HTMLUListElement>(null)
  const navigate = useNavigate()
  const { setPreference } = useTheme()
  const [query, setQuery] = useState('')
  const [active, setActive] = useState(0)
  const admin = canAdminister(useSession().role)

  useEffect(() => {
    if (open) {
      input.current?.focus()
      return
    }
    setQuery('')
    setActive(0)
    input.current?.blur()
  }, [open])

  // A click anywhere else closes the results
  useEffect(() => {
    if (!open) {
      return
    }
    const onPointerDown = (event: PointerEvent) => {
      if (!box.current?.contains(event.target as Node)) {
        onClose()
      }
    }
    document.addEventListener('pointerdown', onPointerDown)
    return () => document.removeEventListener('pointerdown', onPointerDown)
  }, [open, onClose])

  const commands = useMemo<Command[]>(() => {
    const go = (to: string) => () => {
      onClose()
      void navigate(to)
    }
    return [
      ...sectionsFor(admin).map((section) => ({
        id: section.to,
        group: tr('Ir a', 'Go to'),
        label: section.label,
        hint: section.description,
        icon: section.icon,
        run: go(section.to),
      })),
      {
        id: 'review',
        group: tr('Acciones', 'Actions'),
        label: REVIEW_SECTION.label,
        icon: REVIEW_SECTION.icon,
        keywords: 'geocodificar revisar ubicacion',
        run: go(REVIEW_SECTION.to),
      },
      {
        id: 'today-monitor',
        group: tr('Acciones', 'Actions'),
        label: tr('Ver las rutas de hoy en vivo', 'See today’s routes live'),
        icon: SECTIONS[2].icon,
        keywords: tr('camiones gps seguimiento', 'trucks gps tracking'),
        run: go('/monitoreo'),
      },
      {
        id: 'pending-orders',
        group: tr('Acciones', 'Actions'),
        label: tr('Pedidos pendientes', 'Pending orders'),
        icon: SECTIONS[3].icon,
        keywords: tr('sin planificar', 'unplanned'),
        run: go('/pedidos?estado=PENDING'),
      },
      {
        id: 'availability',
        group: tr('Acciones', 'Actions'),
        label: tr('Qué vehículos salen el día', 'Which vehicles go out that day'),
        icon: SECTIONS[5].icon,
        keywords: tr('disponibilidad turnos choferes', 'availability shifts drivers'),
        run: go('/flota?vista=disponibilidad'),
      },
      {
        id: 'theme-light',
        group: tr('Preferencias', 'Preferences'),
        label: tr('Tema claro', 'Light theme'),
        icon: Sun,
        keywords: tr('apariencia', 'appearance'),
        run: () => {
          setPreference('light')
          onClose()
        },
      },
      {
        id: 'theme-dark',
        group: tr('Preferencias', 'Preferences'),
        label: tr('Tema oscuro', 'Dark theme'),
        icon: Moon,
        keywords: tr('apariencia noche', 'appearance night'),
        run: () => {
          setPreference('dark')
          onClose()
        },
      },
      {
        id: 'theme-system',
        group: tr('Preferencias', 'Preferences'),
        label: tr('Tema del sistema', 'System theme'),
        icon: Monitor,
        keywords: tr('apariencia automatico', 'appearance automatic'),
        run: () => {
          setPreference('system')
          onClose()
        },
      },
      {
        id: 'logout',
        group: tr('Cuenta', 'Account'),
        label: tr('Cerrar sesión', 'Sign out'),
        icon: LogOut,
        keywords: tr('salir', 'log out exit'),
        run: () => {
          onClose()
          void auth.logout()
        },
      },
    ]
  }, [admin, navigate, onClose, setPreference])

  const filtered = useMemo(() => {
    const words = normalize(query).split(/\s+/).filter(Boolean)
    if (words.length === 0) {
      return commands
    }
    return commands.filter((command) => {
      const haystack = normalize(`${command.label} ${command.hint ?? ''} ${command.group} ${command.keywords ?? ''}`)
      return words.every((word) => haystack.includes(word))
    })
  }, [commands, query])

  useEffect(() => {
    setActive(0)
  }, [query])

  useEffect(() => {
    list.current?.querySelector('[aria-selected="true"]')?.scrollIntoView({ block: 'nearest' })
  }, [active])

  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key === 'Escape') {
      event.preventDefault()
      onClose()
    } else if (!open) {
      if (event.key === 'ArrowDown' || event.key === 'Enter') {
        event.preventDefault()
        onOpen()
      }
    } else if (event.key === 'ArrowDown') {
      event.preventDefault()
      setActive((index) => (filtered.length === 0 ? 0 : (index + 1) % filtered.length))
    } else if (event.key === 'ArrowUp') {
      event.preventDefault()
      setActive((index) => (filtered.length === 0 ? 0 : (index - 1 + filtered.length) % filtered.length))
    } else if (event.key === 'Enter') {
      event.preventDefault()
      filtered[active]?.run()
    }
  }

  let lastGroup = ''
  return (
    <div ref={box} className={`search${open ? ' open' : ''}`}>
      <button
        type="button"
        className="icon-button search-toggle"
        onClick={open ? onClose : onOpen}
        aria-label={tr('Buscar', 'Search')}
        aria-expanded={open}
      >
        <Search />
      </button>
      <div className="search-panel">
        <div className="search-field">
          <Search />
          <input
            ref={input}
            value={query}
            onChange={(event) => {
              setQuery(event.target.value)
              if (!open) {
                onOpen()
              }
            }}
            onFocus={() => {
              if (!open) {
                onOpen()
              }
            }}
            onKeyDown={onKeyDown}
            placeholder={tr('Buscar pantallas y acciones…', 'Search screens and actions…')}
            aria-label={tr('Buscar', 'Search')}
            role="combobox"
            aria-expanded={open}
            aria-controls="palette-list"
            aria-activedescendant={open && filtered[active] ? `palette-${filtered[active].id}` : undefined}
          />
          <kbd>{open ? 'Esc' : 'Ctrl K'}</kbd>
        </div>
        {open && (
          <div className="search-dropdown">
            <ul className="palette-list" id="palette-list" role="listbox" ref={list}>
              {filtered.length === 0 && (
                <li className="palette-empty">{tr(`Nada coincide con «${query}».`, `Nothing matches “${query}”.`)}</li>
              )}
              {filtered.map((command, index) => {
                const header = command.group !== lastGroup ? command.group : null
                lastGroup = command.group
                const Icon = command.icon
                return (
                  <li key={command.id} role="presentation">
                    {header && <div className="palette-group">{header}</div>}
                    <div
                      id={`palette-${command.id}`}
                      role="option"
                      aria-selected={index === active}
                      className="palette-item"
                      onMouseMove={() => setActive(index)}
                      onClick={command.run}
                    >
                      <Icon />
                      <span>{command.label}</span>
                      {command.hint && <small>{command.hint}</small>}
                    </div>
                  </li>
                )
              })}
            </ul>
            <div className="palette-foot">
              <span>
                <kbd>
                  <ArrowUp size={10} />
                </kbd>
                <kbd>
                  <ArrowDown size={10} />
                </kbd>
                {tr('para moverte', 'to move')}
              </span>
              <span>
                <kbd>
                  <CornerDownLeft size={10} />
                </kbd>
                {tr('para abrir', 'to open')}
              </span>
            </div>
          </div>
        )}
      </div>
    </div>
  )
}
