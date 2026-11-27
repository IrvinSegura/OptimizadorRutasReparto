import {
  CircleDollarSign,
  Clock,
  Hourglass,
  Leaf,
  Milestone,
  Package,
  ShieldAlert,
  ShieldCheck,
  Timer,
  Truck,
  type LucideIcon,
} from 'lucide-react'
import type { Kpis } from '../api/types'
import { KpiTile } from '../components/ui'
import { co2, distance, duration, money } from '../lib/format'
import { type Panel } from './PlannerPage'
import { tr } from '../lib/i18n'

export function KpiStrip({
  kpis,
  feasible,
  hasSolution,
  currency,
  onShow,
}: {
  kpis: Kpis | null
  feasible: boolean
  hasSolution: boolean
  currency: string
  /** Opens the side panel that explains a figure gone wrong */
  onShow: (panel: Panel) => void
}) {
  if (!kpis || !hasSolution) {
    return null
  }
  // A figure gone wrong leads to where it is explained: orders left out, or the rules and late stops
  const items: { label: string; value: string; icon: LucideIcon; bad?: boolean; show?: Panel; showLabel?: string }[] = [
    {
      label: tr('Pedidos asignados', 'Assigned orders'),
      value: tr(
        `${kpis.assignedOrders} de ${kpis.assignedOrders + kpis.unassignedOrders}`,
        `${kpis.assignedOrders} of ${kpis.assignedOrders + kpis.unassignedOrders}`,
      ),
      icon: Package,
      bad: kpis.unassignedOrders > 0,
      show: 'unassigned',
      showLabel: tr('ver los pedidos que quedaron fuera y por qué', 'see the orders left out and why'),
    },
    {
      label: tr('Vehículos', 'Vehicles'),
      value: tr(`${kpis.vehiclesUsed} de ${kpis.vehiclesAvailable}`, `${kpis.vehiclesUsed} of ${kpis.vehiclesAvailable}`),
      icon: Truck,
    },
    { label: tr('Distancia', 'Distance'), value: distance(kpis.distanceMeters), icon: Milestone },
    { label: tr('Manejo', 'Driving'), value: duration(kpis.driveSeconds), icon: Clock },
    { label: tr('Espera', 'Waiting'), value: duration(kpis.waitSeconds), icon: Hourglass },
    {
      label: tr('Llegadas tarde', 'Late arrivals'),
      value: String(kpis.lateStops),
      icon: Timer,
      bad: kpis.lateStops > 0,
      // Late within the tolerance breaks no rule: the routes show which stops
      show: feasible ? 'routes' : 'violations',
      showLabel: feasible
        ? tr('ver las rutas con paradas tarde', 'see the routes with late stops')
        : tr('ver las reglas que se rompen', 'see the broken rules'),
    },
    { label: tr('Costo estimado', 'Estimated cost'), value: money(kpis.costCents, currency), icon: CircleDollarSign },
    // Plans made before emissions were kept have none
    { label: tr('Emisiones', 'Emissions'), value: kpis.co2Grams > 0 ? co2(kpis.co2Grams) : '—', icon: Leaf },
  ]
  return (
    <dl className="kpis">
      <KpiTile
        label={tr('Reglas duras', 'Hard rules')}
        icon={feasible ? ShieldCheck : ShieldAlert}
        value={feasible ? tr('Se cumplen', 'Met') : tr('Se rompen', 'Broken')}
        status={feasible ? 'ok' : 'bad'}
        onOpen={feasible ? undefined : () => onShow('violations')}
        openLabel={tr('ver qué regla rompe cada ruta', 'see which rule each route breaks')}
      />
      {items.map(({ label, value, icon, bad, show, showLabel }) => (
        <KpiTile
          key={label}
          label={label}
          icon={icon}
          value={value}
          valueClassName={bad ? 'text-warning' : undefined}
          onOpen={bad && show ? () => onShow(show) : undefined}
          openLabel={showLabel}
        />
      ))}
    </dl>
  )
}
