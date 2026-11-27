import { useQuery } from '@tanstack/react-query'
import { CopyPlus, RefreshCw } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Link } from 'react-router'
import { plans } from '../api/endpoints'
import type { ScenarioStatus } from '../api/types'
import { ButtonSpinner, Meter } from '../components/ui'
import { tr } from '../lib/i18n'

export function SolvingBanner({ timeLimitSeconds, score }: { timeLimitSeconds: number; score: string | null }) {
  const [elapsed, setElapsed] = useState(0)
  useEffect(() => {
    const started = Date.now()
    const timer = setInterval(() => setElapsed(Math.floor((Date.now() - started) / 1_000)), 500)
    return () => clearInterval(timer)
  }, [])
  return (
    <div className="alert alert-info solving" role="status">
      <div className="solving-head">
        <span>
          <strong>{tr('Optimizando…', 'Optimizing…')}</strong>{' '}
          {tr('el mapa se actualiza con cada plan mejor que encuentra.', 'the map updates with each better plan it finds.')}
        </span>
        <small className="num">
          {tr(`${elapsed} s de ${timeLimitSeconds} s`, `${elapsed} s of ${timeLimitSeconds} s`)}
          {score ? tr(` · calificación ${score}`, ` · score ${score}`) : ''}
        </small>
      </div>
      <Meter
        value={Math.min(elapsed, timeLimitSeconds)}
        max={timeLimitSeconds}
        label={tr('Tiempo de optimización', 'Optimization time')}
      />
    </div>
  )
}

/**
 * Tells when the day's orders moved since the scenario's snapshot, checked every minute: a draft is brought up to
 * date in place and a published plan gets a new scenario to publish over it. Once a driver left, that new scenario
 * plans only the trucks still in the depot, or the new orders go onto routes one by one from Pedidos.
 */
export function ChangesBanner({
  id,
  status,
  serviceDate,
  editable,
  pending,
  onRefresh,
}: {
  id: string
  status: ScenarioStatus
  serviceDate: string
  editable: boolean
  pending: boolean
  onRefresh: () => void
}) {
  const changes = useQuery({
    queryKey: ['plan', id, 'changes'],
    queryFn: () => plans.changes(id),
    enabled: status === 'DRAFT' || status === 'PUBLISHED',
    refetchInterval: 60_000,
  })
  const data = changes.data
  if (!data || (data.newOrders === 0 && data.removedOrders === 0)) {
    return null
  }
  const refs =
    data.newOrderRefs.length > 0
      ? ` (${data.newOrderRefs.join(', ')}${data.newOrders > data.newOrderRefs.length ? '…' : ''})`
      : ''
  const added =
    data.newOrders === 1
      ? tr(`Hay 1 pedido nuevo${refs}`, `There is 1 new order${refs}`)
      : data.newOrders > 1
        ? tr(`Hay ${data.newOrders} pedidos nuevos${refs}`, `There are ${data.newOrders} new orders${refs}`)
        : null
  const removed =
    data.removedOrders === 1
      ? tr(
          '1 pedido ya no está para planear (se canceló, cambió de día o ya salió)',
          '1 order is no longer up for planning (it was cancelled, moved to another day or already left)',
        )
      : data.removedOrders > 1
        ? tr(
            `${data.removedOrders} pedidos ya no están para planear (se cancelaron, cambiaron de día o ya salieron)`,
            `${data.removedOrders} orders are no longer up for planning (they were cancelled, moved to another day or already left)`,
          )
        : null
  if (status === 'PUBLISHED') {
    return (
      <div className="alert alert-warning changes-banner" role="status">
        <span>
          {added} {tr('desde que se publicó este plan.', 'since this plan was published.')}{' '}
          {data.routesStarted ? (
            <>
              {tr(
                'Ya salieron camiones: un escenario actualizado replanea solo los que siguen en el patio, o',
                'Trucks already left: an updated scenario replans only the ones still in the yard, or',
              )}{' '}
              <Link to={`/pedidos?fecha=${serviceDate}&estado=PENDING`}>
                {tr('agrégalos uno a uno a una ruta desde Pedidos', 'add them one by one to a route from Orders')}
              </Link>
              .
            </>
          ) : (
            tr(
              'Crea un escenario actualizado: conserva este plan, acomoda los pedidos nuevos y al publicarlo lo reemplaza.',
              'Create an updated scenario: it keeps this plan, fits in the new orders and replaces it when published.',
            )
          )}
        </span>
        {editable && (
          <button type="button" className="secondary sm" disabled={pending} onClick={onRefresh}>
            {pending ? <ButtonSpinner /> : <CopyPlus />}
            {tr('Crear escenario actualizado', 'Create updated scenario')}
          </button>
        )}
      </div>
    )
  }
  return (
    <div className="alert alert-warning changes-banner" role="status">
      <span>
        {[added, removed].filter(Boolean).join(tr(' y ', ' and '))}{' '}
        {tr(
          'desde que se creó este escenario. Al actualizarlo se conserva el plan y se vuelve a optimizar.',
          'since this scenario was created. Updating it keeps the plan and optimizes again.',
        )}
      </span>
      {editable && (
        <button type="button" className="secondary sm" disabled={pending} onClick={onRefresh}>
          {pending ? <ButtonSpinner /> : <RefreshCw />}
          {tr('Actualizar', 'Update')}
        </button>
      )}
    </div>
  )
}
