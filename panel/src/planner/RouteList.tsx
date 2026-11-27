import {
  ArrowRightLeft,
  CircleDollarSign,
  Clock,
  ListOrdered,
  Lock,
  LockOpen,
  Leaf,
  Milestone,
  Pin,
  PinOff,
  Weight,
} from 'lucide-react'
import { plans } from '../api/endpoints'
import type { ScenarioDetail } from '../api/types'
import { DownloadButton } from '../components/DownloadButton'
import { Badge } from '../components/ui'
import { clock, co2, distance, duration, money, quantities } from '../lib/format'
import { type RouteView } from './plan'
import { tr } from '../lib/i18n'

export function RouteList({
  scenarioId,
  routes,
  dimensions,
  currency,
  selected,
  onSelect,
  downloadable,
  adjustable,
  adjusting,
  onMove,
  onPin,
  onLock,
}: {
  scenarioId: string
  routes: RouteView[]
  dimensions: ScenarioDetail['problem']['dimensions']
  currency: string
  selected: string | null
  onSelect: (vehicleId: string | null) => void
  downloadable: boolean
  /** A draft with a plan: stops move and get fixed by hand */
  adjustable: boolean
  adjusting: boolean
  onMove: (visitId: string) => void
  onPin: (visitId: string, pinned: boolean) => void
  onLock: (vehicleId: string, locked: boolean) => void
}) {
  return (
    <ul className="route-list">
      {routes.map((view) => {
        const isSelected = selected === view.route.vehicleId
        const orders = view.stops.reduce((sum, { visit }) => sum + visit.orderIds.length, 0)
        const late = view.stops.filter(({ stop }) => stop.lateSeconds > 0).length
        return (
          <li key={view.route.vehicleId} className={isSelected ? 'selected' : undefined}>
            <button type="button" className="route-head" onClick={() => onSelect(isSelected ? null : view.route.vehicleId)}>
              <span className="dot" style={{ background: view.color }} />
              <span>
                <strong>{view.shift?.vehicleName ?? tr('Vehículo', 'Vehicle')}</strong>{' '}
                {view.route.locked && (
                  <Badge tone="info">
                    <Lock size={11} /> {tr('Fija', 'Locked')}
                  </Badge>
                )}
                <small className="muted block">
                  {view.shift?.driverName ?? tr('Sin chofer', 'No driver')} ·{' '}
                  {tr(`${view.stops.length} paradas · ${orders} pedidos`, `${view.stops.length} stops · ${orders} orders`)}
                </small>
              </span>
              <span style={{ marginLeft: 'auto' }}>
                {late > 0 ? (
                  <Badge tone="danger">{tr(`${late} tarde`, `${late} late`)}</Badge>
                ) : (
                  <ListOrdered size={16} className="muted" />
                )}
              </span>
            </button>
            <p className="route-facts muted">
              <span>
                <Milestone /> {distance(view.route.distanceMeters)}
              </span>
              <span>
                <Clock /> {duration(view.route.workSeconds)}
              </span>
              <span>
                <CircleDollarSign /> {money(view.route.costCents, currency)}
              </span>
              {view.route.co2Grams > 0 && (
                <span>
                  <Leaf /> {co2(view.route.co2Grams)}
                </span>
              )}
              <span>
                <Weight /> {quantities(view.route.peakLoad, dimensions)}
              </span>
            </p>
            {downloadable && (
              <p className="route-links">
                {adjustable && (
                  <button
                    type="button"
                    className="link"
                    disabled={adjusting}
                    title={
                      view.route.locked
                        ? tr('Al optimizar de nuevo podrá cambiar', 'Optimizing again may change it')
                        : tr(
                            'Al optimizar de nuevo se queda tal cual: mismas paradas en el mismo orden',
                            'Optimizing again keeps it as it is: same stops in the same order',
                          )
                    }
                    onClick={() => onLock(view.route.vehicleId, !view.route.locked)}
                  >
                    {view.route.locked ? <LockOpen /> : <Lock />}
                    {view.route.locked ? tr('Soltar ruta', 'Unlock route') : tr('Fijar ruta', 'Lock route')}
                  </button>
                )}
                <DownloadButton
                  path={plans.routeSheetPath(scenarioId, view.route.vehicleId)}
                  name={tr('hoja-de-ruta.pdf', 'route-sheet.pdf')}
                  label={tr('Hoja de ruta', 'Route sheet')}
                  link
                />
                <DownloadButton
                  path={plans.manifestPath(scenarioId, view.route.vehicleId)}
                  name={tr('manifiesto-de-carga.pdf', 'load-manifest.pdf')}
                  label={tr('Manifiesto', 'Manifest')}
                  link
                />
              </p>
            )}
            {isSelected && (
              <ol className="stop-list">
                {view.stops.map(({ stop, visit, sequence }) => (
                  <li key={stop.visitId} value={sequence} data-seq={sequence} className="stop-row">
                    <span className="stop-text">
                      <strong>{visit.customerName}</strong>{' '}
                      {stop.pinned && <Pin size={12} className="stop-pin" aria-label={tr('Fijada a este camión', 'Pinned to this truck')} />}
                      <small className="muted block">
                        {visit.address} · {tr('llega', 'arrives')} {clock(stop.arrivesAt)}{' '}
                        {stop.lateSeconds > 0 && (
                          <Badge tone="danger">{tr(`tarde ${duration(stop.lateSeconds)}`, `${duration(stop.lateSeconds)} late`)}</Badge>
                        )}
                      </small>
                    </span>
                    {adjustable && (
                      <span className="stop-actions">
                        <button
                          type="button"
                          className="icon-button"
                          aria-pressed={stop.pinned}
                          disabled={adjusting}
                          title={
                            stop.pinned
                              ? tr('Soltarla: al optimizar puede cambiar de camión', 'Unpin it: optimizing may move it to another truck')
                              : tr('Fijarla a este camión', 'Pin it to this truck')
                          }
                          onClick={() => onPin(stop.visitId, !stop.pinned)}
                        >
                          {stop.pinned ? <PinOff /> : <Pin />}
                        </button>
                        <button
                          type="button"
                          className="icon-button"
                          title={tr('Moverla a otro camión o lugar', 'Move it to another truck or spot')}
                          onClick={() => onMove(stop.visitId)}
                        >
                          <ArrowRightLeft />
                        </button>
                      </span>
                    )}
                  </li>
                ))}
              </ol>
            )}
          </li>
        )
      })}
    </ul>
  )
}
