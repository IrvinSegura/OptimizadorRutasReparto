import { useQuery } from '@tanstack/react-query'
import { Lock, Palette } from 'lucide-react'
import { organization } from '../api/endpoints'
import { useSession } from '../api/session'
import { ErrorMessage, PageHeader } from '../components/ui'
import { ROLES, canAdminister } from '../lib/labels'
import { tr } from '../lib/i18n'
import { BrandSection } from './BrandSection'
import { ContactSection, NameSection } from './CompanySections'
import { OperationForm } from './OperationForm'
import { OrganizationHero, SettingsSkeleton } from './OrganizationHero'
import { SECTIONS } from './sections'
import './settings.css'
import { SettingsSection } from './SettingsControls'
import { useActiveSection } from './useActiveSection'

/**
 * The organization's own data and how it works: its name, the phone customers and drivers call, and the operating
 * rules (proof at delivery, tolerances, costs the optimizer weighs). Everyone can read it; owner and administrators
 * change it. Laid out as sections with an index on the side.
 */
export function SettingsPage() {
  const session = useSession()
  const editable = canAdminister(session.role)
  const current = useQuery({ queryKey: ['organization'], queryFn: organization.get })
  const active = useActiveSection(current.isSuccess)
  return (
    <section className="page settings-page">
      <PageHeader
        title={tr('Configuración', 'Settings')}
        description={tr('Los datos de tu empresa y las reglas con las que se planifica, se entrega y se cobra.', 'Your company’s details and the rules for planning, delivering and collecting.')}
      />
      <ErrorMessage error={current.error} />
      {current.isPending ? (
        <SettingsSkeleton />
      ) : (
        current.data && (
          <>
            <OrganizationHero organization={current.data} role={ROLES[session.role]} editable={editable} />
            {!editable && (
              <div className="settings-readonly" role="note">
                <Lock />
                <span>
                  {tr(
                    'Estás viendo la configuración en modo lectura. Solo el propietario y los administradores la cambian.',
                    'You are viewing the settings read-only. Only the owner and admins change them.',
                  )}
                </span>
              </div>
            )}
            <div className="settings-layout">
              <nav className="settings-nav" aria-label={tr('Secciones de la configuración', 'Settings sections')}>
                {SECTIONS.map((section) => (
                  <a
                    key={section.id}
                    href={`#${section.id}`}
                    className={active === section.id ? 'active' : undefined}
                    aria-current={active === section.id ? 'true' : undefined}
                    onClick={(event) => {
                      event.preventDefault()
                      document.getElementById(section.id)?.scrollIntoView({ behavior: 'smooth', block: 'start' })
                    }}
                  >
                    <section.icon />
                    {section.label}
                  </a>
                ))}
              </nav>
              <div className="settings-sections">
                <NameSection organization={current.data} editable={editable} />
                <ContactSection editable={editable} />
                <BrandSection
                  name={current.data.name}
                  editable={editable}
                  wrap={(props) => <SettingsSection id="marca" icon={Palette} title={tr('Marca', 'Brand')} {...props} />}
                />
                <OperationForm key={current.data.updatedAt} organization={current.data} editable={editable} />
              </div>
            </div>
          </>
        )
      )}
    </section>
  )
}
