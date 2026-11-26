import { Check, ChevronDown } from 'lucide-react'
import { useEffect, useRef, useState } from 'react'
import { tr } from '../lib/i18n'

export interface ChipOption<T extends string> {
  value: T
  label: string
  /** Colors the dot: info, success, warning, danger or neutral */
  tone?: string
}

/**
 * One choice at a time as chips: "Todos" plus the first few options in sight and the rest in a small "Más" menu, so a
 * long list keeps to one line. When the chosen option lives in the menu, the menu's chip shows it.
 */
export function ChipFilter<T extends string>({
  label,
  options,
  value,
  onChange,
  visible = 5,
  allLabel = tr('Todos', 'All'),
}: {
  label: string
  options: ChipOption<T>[]
  /** null for all */
  value: T | null
  onChange: (value: T | null) => void
  visible?: number
  allLabel?: string
}) {
  const [open, setOpen] = useState(false)
  const menu = useRef<HTMLDivElement>(null)
  const shown = options.slice(0, visible)
  const more = options.slice(visible)
  const chosenInMenu = more.find((option) => option.value === value)

  useEffect(() => {
    if (!open) {
      return
    }
    const close = (event: MouseEvent) => {
      if (!menu.current?.contains(event.target as Node)) {
        setOpen(false)
      }
    }
    const escape = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setOpen(false)
      }
    }
    document.addEventListener('mousedown', close)
    document.addEventListener('keydown', escape)
    return () => {
      document.removeEventListener('mousedown', close)
      document.removeEventListener('keydown', escape)
    }
  }, [open])

  const pick = (next: T | null) => {
    setOpen(false)
    onChange(next)
  }

  return (
    <div className="chip-group chip-filter" role="group" aria-label={label}>
      <button type="button" className="chip" aria-pressed={value === null} onClick={() => pick(null)}>
        {allLabel}
      </button>
      {shown.map((option) => (
        <button
          key={option.value}
          type="button"
          className={`chip tone-${option.tone ?? 'neutral'}`}
          aria-pressed={value === option.value}
          onClick={() => pick(value === option.value ? null : option.value)}
        >
          <span className="chip-dot" aria-hidden />
          {option.label}
        </button>
      ))}
      {more.length > 0 && (
        <div className="menu chip-more" ref={menu}>
          <button
            type="button"
            className={`chip${chosenInMenu ? ` tone-${chosenInMenu.tone ?? 'neutral'}` : ''}`}
            aria-pressed={Boolean(chosenInMenu)}
            aria-haspopup="menu"
            aria-expanded={open}
            onClick={() => setOpen(!open)}
          >
            {chosenInMenu ? (
              <>
                <span className="chip-dot" aria-hidden />
                {chosenInMenu.label}
              </>
            ) : (
              <>
                {tr('Más', 'More')}
                <span className="chip-more-count">{more.length}</span>
              </>
            )}
            <ChevronDown className={open ? 'chip-chevron open' : 'chip-chevron'} />
          </button>
          {open && (
            <div className="menu-panel chip-menu" role="menu">
              {more.map((option) => (
                <button
                  key={option.value}
                  type="button"
                  role="menuitemradio"
                  aria-checked={value === option.value}
                  className={`menu-item chip-menu-item tone-${option.tone ?? 'neutral'}`}
                  onClick={() => pick(value === option.value ? null : option.value)}
                >
                  <span className="chip-dot" aria-hidden />
                  {option.label}
                  {value === option.value && <Check className="check-mark" />}
                </button>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  )
}
