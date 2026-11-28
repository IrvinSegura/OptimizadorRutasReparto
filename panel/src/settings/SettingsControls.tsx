import { type LucideIcon } from 'lucide-react'
import { type ReactNode } from 'react'

/** A block of the page: what it is about on the left, its form on the right. */
export function SettingsSection({
  id,
  icon: Icon,
  title,
  description,
  children,
  footer,
}: {
  id: string
  icon: LucideIcon
  title: string
  description: ReactNode
  children: ReactNode
  footer?: ReactNode
}) {
  return (
    <section id={id} className="settings-section" aria-labelledby={`${id}-title`}>
      <div className="settings-section-intro">
        <span className="settings-section-icon" aria-hidden>
          <Icon />
        </span>
        <h2 id={`${id}-title`}>{title}</h2>
        <p>{description}</p>
      </div>
      <div className="card settings-card">
        <div className="settings-card-body">{children}</div>
        {footer && <div className="settings-card-footer">{footer}</div>}
      </div>
    </section>
  )
}

export function ReadOnlyValue({ label, value }: { label: string; value: string }) {
  return (
    <div className="settings-value">
      <span>{label}</span>
      <strong>{value}</strong>
    </div>
  )
}

/** A number with its unit beside it: "15 min", "$ 12.50". */
export function UnitInput({
  value,
  onChange,
  prefix,
  suffix,
  ...rest
}: {
  value: string
  onChange: (value: string) => void
  prefix?: string
  suffix?: string
  min?: number
  max?: number
  step?: string
  'aria-describedby'?: string
}) {
  return (
    <span className="unit-input">
      {prefix && <span className="unit-affix">{prefix}</span>}
      <input type="number" inputMode="decimal" value={value} onChange={(event) => onChange(event.target.value)} {...rest} />
      {suffix && <span className="unit-affix">{suffix}</span>}
    </span>
  )
}

/** A yes-or-no setting as a row with a switch. */
export function SwitchRow({
  icon: Icon,
  title,
  description,
  checked,
  onChange,
}: {
  icon: LucideIcon
  title: string
  description: string
  checked: boolean
  onChange: (checked: boolean) => void
}) {
  return (
    <label className="switch-row">
      <span className="switch-row-icon" aria-hidden>
        <Icon />
      </span>
      <span className="switch-row-text">
        <strong>{title}</strong>
        <small>{description}</small>
      </span>
      <input
        type="checkbox"
        role="switch"
        className="switch"
        checked={checked}
        onChange={(event) => onChange(event.target.checked)}
      />
    </label>
  )
}
