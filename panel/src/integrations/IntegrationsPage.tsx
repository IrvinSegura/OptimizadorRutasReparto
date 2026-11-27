import { KeyRound, ShieldAlert, Webhook } from 'lucide-react'
import { useSearchParams } from 'react-router'
import { useSession } from '../api/session'
import { EmptyState, PageHeader } from '../components/ui'
import { canAdminister } from '../lib/labels'
import { tr } from '../lib/i18n'
import { ApiKeys } from './ApiKeys'
import './integrations.css'
import { Webhooks } from './Webhooks'

type Tab = 'webhooks' | 'claves'

const TABS: { id: Tab; label: string; icon: typeof Webhook }[] = [
  { id: 'webhooks', label: 'Webhooks', icon: Webhook },
  { id: 'claves', label: tr('Claves de API', 'API keys'), icon: KeyRound },
]


/**
 * How other systems talk to this one: API keys let a point of sale or an ERP create and read orders, and webhooks tell
 * them when something happens (delivered, failed, on the way, late). Only owners and administrators see it; secrets
 * show once, when they are made.
 */
export function IntegrationsPage() {
  const session = useSession()
  const [params, setParams] = useSearchParams()
  const tab = (params.get('vista') as Tab | null) ?? 'webhooks'
  if (!canAdminister(session.role)) {
    return (
      <section className="page">
        <PageHeader title={tr('Integraciones', 'Integrations')} />
        <EmptyState icon={ShieldAlert} title={tr('Solo para propietario y administradores', 'Only for the owner and admins')}>
          {tr(
            'Las claves de API y los webhooks dan acceso a los datos de la empresa; pídele a un administrador lo que necesites.',
            'API keys and webhooks give access to the company’s data; ask an admin for what you need.',
          )}
        </EmptyState>
      </section>
    )
  }
  return (
    <section className="page">
      <PageHeader
        title={tr('Integraciones', 'Integrations')}
        description={tr(
          'Conecta tu punto de venta, ERP o tienda en línea: que manden pedidos con una clave de API y que se enteren de cada entrega con un webhook.',
          'Connect your point of sale, ERP or online store: have them send orders with an API key and hear about every delivery through a webhook.',
        )}
      />
      <div className="tabs" role="tablist">
        {TABS.map((item) => (
          <button
            key={item.id}
            type="button"
            role="tab"
            aria-selected={tab === item.id}
            onClick={() => setParams({ vista: item.id }, { replace: true })}
          >
            <item.icon />
            {item.label}
          </button>
        ))}
      </div>
      {tab === 'webhooks' ? <Webhooks /> : <ApiKeys />}
    </section>
  )
}
