import { Map as MapIcon, PackageCheck, Route as RouteIcon, Store } from 'lucide-react'
import { useSearchParams } from 'react-router'
import { PageHeader } from '../components/ui'
import { tr } from '../lib/i18n'
import { AutoOrders } from './AutoOrders'
import { DayRoutes } from './DayRoutes'
import './sales.css'
import { Territory } from './Territory'
import { VisitPlans } from './VisitPlans'

// The labels live in salesLabels.ts; re-exported so existing imports keep working
export { frequencyLabel, slotLabel, slotsLabel } from './salesLabels'

type Tab = 'tiendas' | 'territorio' | 'rutas' | 'autopedido'

const TABS: { id: Tab; label: string; icon: typeof Store }[] = [
  { id: 'tiendas', label: tr('Tiendas y frecuencia', 'Stores and frequency'), icon: Store },
  { id: 'territorio', label: tr('Territorio', 'Territory'), icon: MapIcon },
  { id: 'rutas', label: tr('Rutas del día', 'Routes of the day'), icon: RouteIcon },
  { id: 'autopedido', label: tr('Autopedido', 'Auto-orders'), icon: PackageCheck },
]

/**
 * Pre-sales: which stores the reps visit and how often, the territory that gives each store a rep and its days, and
 * the reps' routes of each day.
 */
export function SalesPage() {
  const [params, setParams] = useSearchParams()
  const tab = (params.get('vista') as Tab | null) ?? 'tiendas'
  return (
    <section className="page">
      <PageHeader
        title={tr('Preventa', 'Pre-sales')}
        description={tr(
          'Vendedores que visitan tiendas para levantar los pedidos del día siguiente: cada cuánto se visita cada tienda, qué vendedor y qué días, y sus rutas.',
          'Sales reps who visit stores to take the next day’s orders: how often each store is visited, by which rep and on which days, and their routes.',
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
      {tab === 'tiendas' && <VisitPlans />}
      {tab === 'territorio' && <Territory />}
      {tab === 'rutas' && <DayRoutes />}
      {tab === 'autopedido' && <AutoOrders />}
    </section>
  )
}
