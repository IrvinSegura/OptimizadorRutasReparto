import { CalendarDays, ChevronLeft, ChevronRight, Clock } from 'lucide-react'
import { useCallback, useEffect, useId, useLayoutEffect, useRef, useState, type KeyboardEvent, type MouseEvent, type Ref } from 'react'
import {
  addDays,
  addMonths,
  monthGrid,
  monthTitle,
  parseTime,
  relativeDay,
  shortDate,
  timeLabel,
  today,
} from '../lib/format'
import './pickers.css'
import { language, tr } from '../lib/i18n'

const GAP = 6

/**
 * A popover that opens next to its anchor and follows it while the page scrolls. It lives in the top layer, so a
 * dialog's scrolling body never clips it; a click outside or Escape closes it.
 */
export function useAnchoredPopover() {
  const anchor = useRef<HTMLElement | null>(null)
  const panel = useRef<HTMLDivElement>(null)
  const [open, setOpen] = useState(false)

  const place = useCallback(() => {
    const element = panel.current
    const target = anchor.current
    if (!element || !target) {
      return
    }
    const box = target.getBoundingClientRect()
    const width = element.offsetWidth
    const height = element.offsetHeight
    // Below the anchor unless it does not fit there and fits better above
    const below = box.bottom + GAP + height <= window.innerHeight || box.top < height + GAP
    element.style.top = `${below ? box.bottom + GAP : box.top - GAP - height}px`
    element.style.left = `${Math.max(8, Math.min(box.left, window.innerWidth - width - 8))}px`
  }, [])

  useEffect(() => {
    const element = panel.current
    if (!element) {
      return
    }
    const onToggle = (event: Event) => setOpen((event as ToggleEvent).newState === 'open')
    element.addEventListener('toggle', onToggle)
    return () => element.removeEventListener('toggle', onToggle)
  }, [])

  useLayoutEffect(() => {
    if (!open) {
      return
    }
    place()
    window.addEventListener('resize', place)
    window.addEventListener('scroll', place, true)
    return () => {
      window.removeEventListener('resize', place)
      window.removeEventListener('scroll', place, true)
    }
  }, [open, place])

  const show = useCallback(() => {
    const element = panel.current
    if (element && !element.matches(':popover-open')) {
      element.showPopover()
      place()
    }
  }, [place])

  const hide = useCallback(() => {
    const element = panel.current
    if (element?.matches(':popover-open')) {
      element.hidePopover()
    }
  }, [])

  return { anchor, panel, open, show, hide }
}

// Fields wrap their control in a <label>: a click on a popover's blank space would otherwise reach the label and
// toggle the field again
export function keepFromLabel(event: MouseEvent<HTMLDivElement>) {
  if (!(event.target as Element).closest('button, input')) {
    event.preventDefault()
  }
}

const STEP_MINUTES = 30
const TIMES = Array.from({ length: (24 * 60) / STEP_MINUTES }, (_, index) => {
  const minutes = index * STEP_MINUTES
  return `${String(Math.floor(minutes / 60)).padStart(2, '0')}:${String(minutes % 60).padStart(2, '0')}`
})

/**
 * A time of day as "HH:MM", or '' when empty. People type it the way they say it ("8", "830", "4:30 pm") or pick it
 * from a list every half hour.
 */
export function TimeInput({
  value,
  onChange,
  onBlur,
  name,
  id,
  ref,
  disabled,
  placeholder = tr('Elige la hora', 'Choose the time'),
  invalid,
}: {
  value: string | null | undefined
  onChange: (time: string) => void
  onBlur?: () => void
  name?: string
  id?: string
  ref?: Ref<HTMLInputElement>
  disabled?: boolean
  placeholder?: string
  invalid?: boolean
}) {
  const time = value ? value.slice(0, 5) : ''
  const [text, setText] = useState(time ? timeLabel(time) : '')
  const [active, setActive] = useState(-1)
  const listId = useId()
  const popover = useAnchoredPopover()
  const list = useRef<HTMLUListElement>(null)
  const typed = useRef(false)

  // Another source (a reset, the form's default) changed the value
  useEffect(() => setText(time ? timeLabel(time) : ''), [time])

  // Opens on the chosen time, or around the start of a working day
  useEffect(() => {
    if (!popover.open) {
      return
    }
    const index = time ? TIMES.findIndex((candidate) => candidate >= time) : TIMES.indexOf('08:00')
    setActive(index)
    typed.current = false
    list.current?.children[Math.max(0, index - 2)]?.scrollIntoView({ block: 'start' })
  }, [popover.open, time])

  const commit = (next: string) => {
    onChange(next)
    setText(next ? timeLabel(next) : '')
  }

  const settle = () => {
    if (!text.trim()) {
      commit('')
      return
    }
    const parsed = parseTime(text)
    // Something unreadable goes back to what was there
    commit(parsed ?? time)
  }

  const onKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault()
      popover.show()
      const next = Math.max(0, Math.min(TIMES.length - 1, active + (event.key === 'ArrowDown' ? 1 : -1)))
      setActive(next)
      typed.current = false
      list.current?.children[next]?.scrollIntoView({ block: 'nearest' })
    } else if (event.key === 'Enter') {
      // Never submits the form from here: Enter settles the time
      event.preventDefault()
      // What was typed wins over the highlighted option
      if (!typed.current && popover.open && active >= 0) {
        commit(TIMES[active])
      } else {
        settle()
      }
      popover.hide()
    } else if (event.key === 'Escape' && popover.open) {
      event.preventDefault()
      event.stopPropagation()
      popover.hide()
    }
  }

  return (
    <div className={`time-input${invalid ? ' invalid' : ''}`}>
      <Clock aria-hidden />
      <input
        ref={(element) => {
          popover.anchor.current = element
          if (typeof ref === 'function') {
            ref(element)
          } else if (ref) {
            ref.current = element
          }
        }}
        id={id}
        name={name}
        value={text}
        disabled={disabled}
        placeholder={placeholder}
        autoComplete="off"
        inputMode="text"
        role="combobox"
        aria-expanded={popover.open}
        aria-controls={listId}
        aria-invalid={invalid || undefined}
        onFocus={popover.show}
        onClick={popover.show}
        onChange={(event) => {
          typed.current = true
          setText(event.target.value)
        }}
        onKeyDown={onKeyDown}
        onBlur={(event) => {
          // A click on the list keeps the focus story going; the option itself commits
          if (!popover.panel.current?.contains(event.relatedTarget as Node | null)) {
            settle()
            popover.hide()
          }
          onBlur?.()
        }}
      />
      <div ref={popover.panel} popover="auto" className="picker-popover time-popover" onClick={keepFromLabel}>
        <ul ref={list} id={listId} role="listbox" aria-label={tr('Horas', 'Times')}>
          {TIMES.map((candidate, index) => (
            <li key={candidate} role="presentation">
              <button
                type="button"
                role="option"
                tabIndex={-1}
                aria-selected={candidate === time}
                className={index === active ? 'active' : undefined}
                onMouseDown={(event) => event.preventDefault()}
                onClick={() => {
                  commit(candidate)
                  popover.hide()
                }}
              >
                {timeLabel(candidate)}
              </button>
            </li>
          ))}
        </ul>
      </div>
    </div>
  )
}

const WEEKDAYS = language === 'en' ? ['Mo', 'Tu', 'We', 'Th', 'Fr', 'Sa', 'Su'] : ['lu', 'ma', 'mi', 'ju', 'vi', 'sá', 'do']

/**
 * A day as "YYYY-MM-DD", or '' when empty, picked on a month calendar. Days before `min` or after `max` can't be
 * picked.
 */
export function DateInput({
  value,
  onChange,
  onBlur,
  name,
  id,
  ref,
  min,
  max,
  disabled,
  placeholder = tr('Elige el día', 'Choose the day'),
  invalid,
  className,
  showRelative = true,
}: {
  value: string | null | undefined
  onChange: (date: string) => void
  onBlur?: () => void
  name?: string
  id?: string
  ref?: Ref<HTMLButtonElement>
  min?: string
  max?: string
  disabled?: boolean
  placeholder?: string
  invalid?: boolean
  className?: string
  showRelative?: boolean
}) {
  const popoverId = useId()
  const popover = useAnchoredPopover()
  const date = value ?? ''
  const relative = date && showRelative ? relativeDay(date) : null
  return (
    <>
      <button
        ref={(element) => {
          popover.anchor.current = element
          if (typeof ref === 'function') {
            ref(element)
          } else if (ref) {
            ref.current = element
          }
        }}
        type="button"
        id={id}
        name={name}
        disabled={disabled}
        className={`date-input${invalid ? ' invalid' : ''}${className ? ` ${className}` : ''}`}
        popoverTarget={popoverId}
        aria-haspopup="dialog"
        aria-expanded={popover.open}
        aria-invalid={invalid || undefined}
        onBlur={onBlur}
      >
        <CalendarDays aria-hidden />
        <span className={date ? 'date-input-value' : 'date-input-value placeholder'}>
          {date ? shortDate(date) : placeholder}
        </span>
        {relative && <span className="date-input-relative">{relative}</span>}
      </button>
      <div
        ref={popover.panel}
        id={popoverId}
        popover="auto"
        className="picker-popover"
        role="dialog"
        aria-label={tr('Calendario', 'Calendar')}
        onClick={keepFromLabel}
      >
        {popover.open && (
          <Calendar
            value={date}
            min={min}
            max={max}
            onPick={(day) => {
              onChange(day)
              popover.hide()
              popover.anchor.current?.focus()
            }}
          />
        )}
      </div>
    </>
  )
}

function Calendar({
  value,
  min,
  max,
  onPick,
}: {
  value: string
  min?: string
  max?: string
  onPick: (date: string) => void
}) {
  const now = today()
  const [focused, setFocused] = useState(value || (min && min > now ? min : now))
  const [month, setMonth] = useState(focused.slice(0, 7))
  const grid = useRef<HTMLDivElement>(null)
  const allowed = (day: string) => (!min || day >= min) && (!max || day <= max)

  useEffect(() => {
    grid.current?.querySelector<HTMLButtonElement>(`[data-day="${focused}"]`)?.focus()
  }, [focused, month])

  const move = (days: number) => {
    const next = addDays(focused, days)
    setFocused(next)
    setMonth(next.slice(0, 7))
  }

  return (
    <div className="calendar">
      <header className="calendar-header">
        <button
          type="button"
          className="icon-button"
          aria-label={tr('Mes anterior', 'Previous month')}
          onClick={() => setMonth(addMonths(month, -1))}
        >
          <ChevronLeft />
        </button>
        <strong className="capitalize">{monthTitle(month)}</strong>
        <button
          type="button"
          className="icon-button"
          aria-label={tr('Mes siguiente', 'Next month')}
          onClick={() => setMonth(addMonths(month, 1))}
        >
          <ChevronRight />
        </button>
      </header>
      <div className="calendar-grid" role="grid" ref={grid}>
        {WEEKDAYS.map((day) => (
          <span key={day} className="calendar-weekday" role="columnheader">
            {day}
          </span>
        ))}
        {monthGrid(month).map((day) => {
          const inMonth = day.startsWith(month)
          return (
            <button
              key={day}
              type="button"
              data-day={day}
              role="gridcell"
              tabIndex={day === focused ? 0 : -1}
              disabled={!allowed(day)}
              aria-selected={day === value}
              aria-current={day === now ? 'date' : undefined}
              className={inMonth ? undefined : 'outside'}
              onClick={() => onPick(day)}
              onKeyDown={(event) => {
                const steps: Record<string, number> = { ArrowLeft: -1, ArrowRight: 1, ArrowUp: -7, ArrowDown: 7 }
                if (steps[event.key]) {
                  event.preventDefault()
                  move(steps[event.key])
                }
              }}
            >
              {Number(day.slice(8))}
            </button>
          )
        })}
      </div>
      <footer className="calendar-footer">
        <button type="button" className="ghost sm" disabled={!allowed(now)} onClick={() => onPick(now)}>
          {tr('Hoy', 'Today')}
        </button>
        <button
          type="button"
          className="ghost sm"
          disabled={!allowed(addDays(now, 1))}
          onClick={() => onPick(addDays(now, 1))}
        >
          {tr('Mañana', 'Tomorrow')}
        </button>
      </footer>
    </div>
  )
}
