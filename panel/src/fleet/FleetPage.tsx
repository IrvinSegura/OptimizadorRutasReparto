import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Archive, CalendarCheck, MapIcon, ShieldBan, Truck, UserRound, Warehouse } from 'lucide-react'
import { useSearchParams } from 'react-router'
import { fleet } from '../api/endpoints'
import { useSession } from '../api/session'
import { ArchivedList } from '../components/ArchivedList'
import { PageHeader } from '../components/ui'
import { canAdminister } from '../lib/labels'
import { Availability } from './AvailabilityTab'
import { DeliveryZones } from './DeliveryZonesTab'
import { Depots } from './DepotsTab'
import { Drivers } from './DriversTab'
import { Vehicles } from './VehiclesTab'
import { Zones } from './ZonesTab'
import { tr } from '../lib/i18n'

type Tab = 'almacenes' | 'vehiculos' | 'choferes' | 'disponibilidad' | 'reparto' | 'zonas' | 'archivados'

const TABS: { id: Tab; label: string; icon: typeof Truck }[] = [
  { id: 'disponibilidad', label: tr('Salen el día', 'Out on the day'), icon: CalendarCheck },
  { id: 'vehiculos', label: tr('Vehículos', 'Vehicles'), icon: Truck },
  { id: 'choferes', label: tr('Choferes', 'Drivers'), icon: UserRound },
  { id: 'almacenes', label: tr('Almacenes', 'Depots'), icon: Warehouse },
  { id: 'reparto', label: tr('Zonas de reparto', 'Delivery zones'), icon: MapIcon },
  { id: 'zonas', label: tr('Zonas restringidas', 'Restricted zones'), icon: ShieldBan },
  { id: 'archivados', label: tr('Archivados', 'Archived'), icon: Archive },
]

export function FleetPage() {
  const [params, setParams] = useSearchParams()
  const tab = (params.get('vista') as Tab | null) ?? 'disponibilidad'
  return (
    <section className="page">
      <PageHeader
        title={tr('Flota', 'Fleet')}
        description={tr(
          'Almacenes, vehículos con su capacidad y equipo, choferes con sus turnos, y quién sale cada día.',
          'Depots, vehicles with their capacity and equipment, drivers with their shifts, and who goes out each day.',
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
      {tab === 'almacenes' && <Depots />}
      {tab === 'vehiculos' && <Vehicles />}
      {tab === 'choferes' && <Drivers />}
      {tab === 'disponibilidad' && <Availability />}
      {tab === 'reparto' && <DeliveryZones />}
      {tab === 'zonas' && <Zones />}
      {tab === 'archivados' && <ArchivedFleet />}
    </section>
  )
}

const BLOCKERS: Record<string, string> = {
  DEPOT_ARCHIVED: tr('restaura primero su almacén', 'restore its depot first'),
  PLATE_TAKEN: tr('otro vehículo activo tiene su placa', 'another active vehicle has its plate'),
}

const CATALOG_ICON = { DEPOT: Warehouse, VEHICLE: Truck, DRIVER: UserRound }

/** Depots, vehicles and drivers archived, to bring back as they were. */
function ArchivedFleet() {
  const session = useSession()
  const queryClient = useQueryClient()
  const archived = useQuery({ queryKey: ['fleet-archived'], queryFn: fleet.archived })
  return (
    <ArchivedList
      loading={archived.isPending}
      error={archived.error}
      canRestore={canAdminister(session.role)}
      emptyText={tr(
        'Lo que archives en almacenes, vehículos o choferes aparece aquí para restaurarlo.',
        'What you archive in depots, vehicles or drivers shows here so you can restore it.',
      )}
      onRestored={() => {
        for (const key of ['fleet-archived', 'depots', 'vehicles', 'drivers']) {
          void queryClient.invalidateQueries({ queryKey: [key] })
        }
      }}
      rows={archived.data?.map((item) => ({
        key: `${item.catalog}-${item.id}`,
        icon: CATALOG_ICON[item.catalog],
        title: item.name,
        detail: item.detail,
        archivedAt: item.archivedAt,
        blocker: item.blocker ? BLOCKERS[item.blocker] : null,
        restore: () => fleet.restore(item.catalog, item.id),
      }))}
    />
  )
}
