import { Check, Copy } from 'lucide-react'
import { useState, type ReactNode } from 'react'
import { Field } from '../components/ui'
import { tr } from '../lib/i18n'

/** A secret the API returns once: read-only, selected on focus, with a copy button. */
export function SecretShown({
  label,
  value,
  note,
  onClose,
  children,
}: {
  label: string
  value: string
  note: string
  onClose: () => void
  children?: ReactNode
}) {
  const [copied, setCopied] = useState(false)
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(value)
      setCopied(true)
    } catch {
      setCopied(false)
    }
  }
  return (
    <div className="stack">
      <p className="alert alert-warning">{note}</p>
      <Field label={label}>
        <input readOnly className="mono" value={value} onFocus={(event) => event.target.select()} />
      </Field>
      {children}
      <div className="actions">
        <button type="button" className="secondary" onClick={onClose}>
          {tr('Listo', 'Done')}
        </button>
        <button type="button" onClick={() => void copy()}>
          {copied ? <Check /> : <Copy />}
          {copied ? tr('Copiado', 'Copied') : tr('Copiar', 'Copy')}
        </button>
      </div>
    </div>
  )
}
