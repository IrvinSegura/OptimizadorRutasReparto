import { Clock, Globe, Wallet } from 'lucide-react'
import type { OrganizationView } from '../api/types'
import { Badge, Skeleton } from '../components/ui'
import { tr } from '../lib/i18n'
import { BrandMark, useBrand } from './BrandSection'
import { createdOn, zoneName } from './settingsFormat'

export function SettingsSkeleton() {
  return (
    <div className="settings-skeleton" aria-busy="true" aria-label={tr('Cargando la configuración', 'Loading the settings')}>
      <div className="card settings-hero">
        <span className="skeleton settings-logo" />
        <span className="settings-skeleton-lines">
          <Skeleton width="40%" height={16} />
          <Skeleton width="65%" />
        </span>
      </div>
      {[0, 1].map((index) => (
        <div key={index} className="settings-section">
          <span className="settings-skeleton-lines">
            <Skeleton width="50%" height={14} />
            <Skeleton width="80%" />
          </span>
          <div className="card settings-card">
            <div className="settings-card-body">
              <Skeleton width="30%" />
              <Skeleton height={36} />
            </div>
          </div>
        </div>
      ))}
    </div>
  )
}

/** Who the company is at a glance: its mark, name, and the settings everything else depends on. */
export function OrganizationHero({
  organization: current,
  role,
  editable,
}: {
  organization: OrganizationView
  role: string
  editable: boolean
}) {
  const brand = useBrand()
  return (
    <div className="card settings-hero">
      <BrandMark name={current.name} brand={brand.data} className="settings-logo" />
      <div className="settings-hero-main">
        <h2>{current.name}</h2>
        <ul className="settings-hero-facts">
          <li>
            <Globe />
            {zoneName(current.timeZone)}
          </li>
          <li>
            <Wallet />
            {current.currency}
          </li>
          <li>
            <Clock />
            {tr('Desde', 'Since')} {createdOn(current)}
          </li>
        </ul>
      </div>
      <div className="settings-hero-side">
        <span className="settings-hero-label">{tr('Tu rol', 'Your role')}</span>
        <Badge tone={editable ? 'info' : 'neutral'}>{role}</Badge>
      </div>
    </div>
  )
}
