import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { Search } from 'lucide-react'
import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode, type Ref } from 'react'
import { customers } from '../api/endpoints'
import type { CustomerSummary } from '../api/types'
import { keepFromLabel, useAnchoredPopover } from '../components/pickers'
import '../components/pickers.css'
import { tr } from '../lib/i18n'

const RESULTS = 8
const TYPING_PAUSE_MS = 200

/**
 * A customer's code, found by typing part of its code or name: matches show below as the person types, and the
 * chosen customer's name stays beside the code. A code typed in full works without picking it.
 */
export function CustomerInput({
  value,
  onChange,
  onBlur,
  name,
  id,
  ref,
  disabled,
  invalid,
  placeholder = tr('Código o nombre', 'Code or name'),
}: {
  value: string | null | undefined
  onChange: (code: string) => void
  onBlur?: () => void
  name?: string
  id?: string
  ref?: Ref<HTMLInputElement>
  disabled?: boolean
  invalid?: boolean
  placeholder?: string
}) {
  const code = value ?? ''
  const [text, setText] = useState(code)
  const [query, setQuery] = useState(code)
  const [active, setActive] = useState(-1)
  const [picked, setPicked] = useState<CustomerSummary | null>(null)
  const listId = useId()
  const popover = useAnchoredPopover()
  const list = useRef<HTMLUListElement>(null)

  // Another source (a reset, the form's default) changed the value
  useEffect(() => setText(code), [code])

  // Asks once the person pauses, not on every key
  useEffect(() => {
    const timer = window.setTimeout(() => setQuery(text.trim()), TYPING_PAUSE_MS)
    return () => window.clearTimeout(timer)
  }, [text])

  const results = useQuery({
    queryKey: ['customer-search', query],
    queryFn: () => customers.search(query, 0, RESULTS),
    enabled: popover.open,
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  })
  const found = results.data?.items ?? []

  // New results highlight the first one, so Enter takes the best match
  useEffect(() => setActive((results.data?.items.length ?? 0) > 0 ? 0 : -1), [results.data])

  // At least as wide as the field, wider when codes or names are long
  useEffect(() => {
    if (popover.open && popover.panel.current && popover.anchor.current) {
      popover.panel.current.style.minWidth = `${popover.anchor.current.offsetWidth}px`
    }
  }, [popover.open, popover.panel, popover.anchor])

  const typed = text.trim().toLowerCase()
  const chosen =
    picked && picked.code.toLowerCase() === typed
      ? picked
      : (found.find((customer) => customer.code.toLowerCase() === typed) ?? null)

  const pick = (customer: CustomerSummary) => {
    setPicked(customer)
    setText(customer.code)
    onChange(customer.code)
    popover.hide()
  }

  const onKeyDown = (event: KeyboardEvent<HTMLInputElement>) => {
    if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
      event.preventDefault()
      popover.show()
      if (found.length === 0) {
        return
      }
      const next = Math.max(0, Math.min(found.length - 1, active + (event.key === 'ArrowDown' ? 1 : -1)))
      setActive(next)
      list.current?.children[next]?.scrollIntoView({ block: 'nearest' })
    } else if (event.key === 'Enter') {
      // While the list is open Enter picks the highlighted customer, or just closes the list; it never submits
      if (popover.open) {
        event.preventDefault()
        if (active >= 0 && found[active]) {
          pick(found[active])
        } else {
          popover.hide()
        }
      }
    } else if (event.key === 'Escape' && popover.open) {
      event.preventDefault()
      event.stopPropagation()
      popover.hide()
    }
  }

  return (
    <div className={`customer-input${invalid ? ' invalid' : ''}`}>
      <Search aria-hidden />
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
        spellCheck={false}
        role="combobox"
        aria-autocomplete="list"
        aria-expanded={popover.open}
        aria-controls={listId}
        aria-invalid={invalid || undefined}
        onFocus={popover.show}
        onClick={popover.show}
        onChange={(event) => {
          setText(event.target.value)
          onChange(event.target.value)
          popover.show()
        }}
        onKeyDown={onKeyDown}
        onBlur={(event) => {
          if (!popover.panel.current?.contains(event.relatedTarget as Node | null)) {
            popover.hide()
          }
          onBlur?.()
        }}
      />
      {chosen && (
        <span className="customer-input-name" title={chosen.name}>
          {chosen.name}
        </span>
      )}
      <div ref={popover.panel} popover="auto" className="picker-popover customer-popover" onClick={keepFromLabel}>
        {results.isPending ? (
          <p className="customer-popover-note">{tr('Buscando…', 'Searching…')}</p>
        ) : results.error ? (
          <p className="customer-popover-note">{tr('No se pudo buscar. Escribe el código completo.', 'Could not search. Enter the full code.')}</p>
        ) : found.length === 0 ? (
          <p className="customer-popover-note">
            {query ? tr(`Ningún cliente con «${query}».`, `No customer with “${query}”.`) : tr('Todavía no hay clientes.', 'No customers yet.')}
          </p>
        ) : (
          <ul ref={list} id={listId} role="listbox" aria-label={tr('Clientes', 'Customers')}>
            {found.map((customer, index) => (
              <li key={customer.id} role="presentation">
                <button
                  type="button"
                  role="option"
                  tabIndex={-1}
                  aria-selected={customer.code === code}
                  className={index === active ? 'active' : undefined}
                  onMouseDown={(event) => event.preventDefault()}
                  onMouseEnter={() => setActive(index)}
                  onClick={() => pick(customer)}
                >
                  <span className="customer-option-code">{highlight(customer.code, query)}</span>
                  <span className="customer-option-text">
                    <span className="customer-option-name">{highlight(customer.name, query)}</span>
                    {customer.mainLocation && (
                      <span className="customer-option-address">
                        {customer.mainLocation.formattedAddress ?? customer.mainLocation.addressLine}
                      </span>
                    )}
                  </span>
                </button>
              </li>
            ))}
          </ul>
        )}
        {results.data && results.data.total > found.length && (
          <p className="customer-popover-note">
            {tr(
              `${results.data.total - found.length} más: sigue escribiendo para encontrarlo.`,
              `${results.data.total - found.length} more: keep typing to find it.`,
            )}
          </p>
        )}
      </div>
    </div>
  )
}

// The part that matched what was typed, in bold
function highlight(text: string, query: string): ReactNode {
  const at = query ? text.toLowerCase().indexOf(query.toLowerCase()) : -1
  if (at < 0) {
    return text
  }
  return (
    <>
      {text.slice(0, at)}
      <mark>{text.slice(at, at + query.length)}</mark>
      {text.slice(at + query.length)}
    </>
  )
}
