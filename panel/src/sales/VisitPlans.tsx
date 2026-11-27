import { useQuery } from '@tanstack/react-query'
import { Plus, Store } from 'lucide-react'
import { useMemo, useState } from 'react'
import { sales } from '../api/endpoints'
import { useSession } from '../api/session'
import type { VisitPlanView } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { Badge, ErrorMessage } from '../components/ui'
import { canPlan, DAYS } from '../lib/labels'
import { tr } from '../lib/i18n'
import { frequencyLabel, slotsLabel } from './salesLabels'
import { AddAllDialog, VisitPlanDialog } from './VisitPlanDialogs'

const planHelper = columnHelper<VisitPlanView>()

export function VisitPlans() {
  const session = useSession()
  const planner = canPlan(session.role)
  const plans = useQuery({ queryKey: ['sales', 'visit-plans'], queryFn: sales.visitPlans })
  const [editing, setEditing] = useState<VisitPlanView | null>(null)
  const [adding, setAdding] = useState(false)
  const columns = useMemo(
    () =>
      planHelper.columns([
        planHelper.accessor('customerName', {
          header: tr('Tienda', 'Store'),
          cell: (info) => (
            <div className="results-customer">
              <strong>{info.getValue() ?? '—'}</strong>
              <span className="mono muted">
                {[info.row.original.customerCode, info.row.original.label].filter(Boolean).join(' · ')}
              </span>
            </div>
          ),
        }),
        planHelper.display({
          id: 'frequency',
          header: tr('Frecuencia', 'Frequency'),
          cell: (info) => frequencyLabel(info.row.original),
        }),
        planHelper.accessor('allowedDays', {
          header: tr('Puede', 'Allowed'),
          cell: (info) =>
            info.getValue().length === 6 && !info.getValue().includes('SUNDAY')
              ? tr('Lun a sáb', 'Mon to Sat')
              : info
                  .getValue()
                  .map((day) => DAYS[day].slice(0, 2))
                  .join(' '),
        }),
        planHelper.accessor('visitMinutes', {
          header: tr('Visita', 'Visit'),
          cell: (info) => `${info.getValue()} min`,
          meta: { align: 'end' },
        }),
        planHelper.accessor('repName', {
          header: tr('Vendedor', 'Sales rep'),
          cell: (info) => info.getValue() ?? <span className="muted">{tr('Sin asignar', 'Unassigned')}</span>,
        }),
        planHelper.accessor('slots', {
          header: tr('Días', 'Days'),
          cell: (info) => slotsLabel(info.getValue(), info.row.original.frequency),
        }),
        planHelper.accessor('mapped', {
          header: tr('Mapa', 'Map'),
          cell: (info) => (info.getValue() ? '' : <Badge tone="warning">{tr('Sin ubicar', 'Not located')}</Badge>),
        }),
      ]),
    [],
  )
  return (
    <>
      {planner && (
        <div className="toolbar end">
          <button type="button" onClick={() => setAdding(true)}>
            <Plus />
            {tr('Agregar tiendas', 'Add stores')}
          </button>
        </div>
      )}
      <ErrorMessage error={plans.error} />
      <DataTable
        columns={columns}
        data={plans.data ?? []}
        rowKey={(row) => row.locationId}
        loading={plans.isPending}
        onRowClick={planner ? (row) => setEditing(row) : undefined}
        emptyIcon={Store}
        emptyTitle={tr('Ninguna tienda en preventa', 'No stores in pre-sales')}
        empty={tr(
          'Agrega las tiendas que visitan los vendedores; después optimiza el territorio para repartirlas.',
          'Add the stores the sales reps visit; then optimize the territory to split them up.',
        )}
      />
      {adding && <AddAllDialog onClose={() => setAdding(false)} />}
      {editing && <VisitPlanDialog plan={editing} onClose={() => setEditing(null)} />}
    </>
  )
}
