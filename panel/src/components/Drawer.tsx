import { X } from 'lucide-react'
import { useEffect, useId, useRef, type ReactNode } from 'react'
import './drawer.css'
import { tr } from '../lib/i18n'

/**
 * A panel that slides in from the right with everything about one thing: a stop, an order, a customer. Escape, the
 * close button or a click outside it closes it.
 */
export function Drawer({
  title,
  subtitle,
  lead,
  badge,
  footer,
  onClose,
  children,
}: {
  title: ReactNode
  subtitle?: ReactNode
  /** The round mark before the title: a stop's number or an icon */
  lead?: ReactNode
  badge?: ReactNode
  footer?: ReactNode
  onClose: () => void
  children: ReactNode
}) {
  const dialog = useRef<HTMLDialogElement>(null)
  const titleId = useId()
  useEffect(() => {
    const element = dialog.current
    element?.showModal()
    return () => element?.close()
  }, [])

  return (
    <dialog
      ref={dialog}
      className="drawer"
      aria-labelledby={titleId}
      onCancel={(event) => {
        event.preventDefault()
        onClose()
      }}
      onClick={(event) => event.target === dialog.current && onClose()}
    >
      <header className="drawer-header">
        {lead && <span className="drawer-seq">{lead}</span>}
        <div className="grow">
          <h2 id={titleId}>{title}</h2>
          {subtitle && <p className="muted">{subtitle}</p>}
        </div>
        {badge}
        <button type="button" className="icon-button" onClick={onClose} aria-label={tr('Cerrar', 'Close')}>
          <X />
        </button>
      </header>
      <div className="drawer-body">{children}</div>
      {footer && <footer className="drawer-footer">{footer}</footer>}
    </dialog>
  )
}
