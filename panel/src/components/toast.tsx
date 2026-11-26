import { CircleAlert, CircleCheck, Info, X } from 'lucide-react'
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { tr } from '../lib/i18n'

type ToastKind = 'success' | 'error' | 'info'

interface ToastItem {
  id: number
  kind: ToastKind
  title: string
  description?: string
}

type Notify = (title: string, description?: string) => void

interface ToastApi {
  success: Notify
  error: Notify
  info: Notify
}

const ToastContext = createContext<ToastApi>({ success: () => {}, error: () => {}, info: () => {} })

const ICONS = { success: CircleCheck, error: CircleAlert, info: Info }

// Long enough to read a sentence; errors stay a little longer
const DURATION: Record<ToastKind, number> = { success: 4_000, info: 4_500, error: 7_000 }

/** Short confirmations in a corner ("Pedido guardado"), so a closed dialog still tells the person it worked. */
export function ToastProvider({ children }: { children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([])
  const next = useRef(0)

  const dismiss = useCallback((id: number) => setItems((current) => current.filter((item) => item.id !== id)), [])

  const push = useCallback((kind: ToastKind, title: string, description?: string) => {
    const id = ++next.current
    // At most four on screen; the oldest leaves first
    setItems((current) => [...current.slice(-3), { id, kind, title, description }])
  }, [])

  const api = useMemo<ToastApi>(
    () => ({
      success: (title, description) => push('success', title, description),
      error: (title, description) => push('error', title, description),
      info: (title, description) => push('info', title, description),
    }),
    [push],
  )

  return (
    <ToastContext.Provider value={api}>
      {children}
      <div className="toasts" aria-live="polite" aria-relevant="additions">
        {items.map((item) => (
          <Toast key={item.id} item={item} onDismiss={dismiss} />
        ))}
      </div>
    </ToastContext.Provider>
  )
}

function Toast({ item, onDismiss }: { item: ToastItem; onDismiss: (id: number) => void }) {
  const Icon = ICONS[item.kind]
  const [paused, setPaused] = useState(false)
  useEffect(() => {
    if (paused) {
      return
    }
    const timer = setTimeout(() => onDismiss(item.id), DURATION[item.kind])
    return () => clearTimeout(timer)
  }, [item.id, item.kind, onDismiss, paused])
  return (
    <div
      className={`toast ${item.kind}`}
      role={item.kind === 'error' ? 'alert' : 'status'}
      onMouseEnter={() => setPaused(true)}
      onMouseLeave={() => setPaused(false)}
    >
      <Icon />
      <div className="toast-text">
        <strong>{item.title}</strong>
        {item.description && <span>{item.description}</span>}
      </div>
      <button type="button" className="icon-button" onClick={() => onDismiss(item.id)} aria-label={tr('Cerrar aviso', 'Close notice')}>
        <X />
      </button>
    </div>
  )
}

export function useToast(): ToastApi {
  return useContext(ToastContext)
}
