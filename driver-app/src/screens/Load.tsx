import { Check, PackageCheck, Recycle, Undo2 } from 'lucide-react'
import { useEffect, useState } from 'react'
import { Screen, SubmitBar } from '../components/ui'
import { loadedStops, setLoaded } from '../offline/db'
import { load } from '../lib/format'
import { loadOrder, toggle, totals } from '../route/manifest'
import type { DriverDay } from '../api/types'
import type { Go } from './navigation'

/**
 * The load manifest on the phone: every stop's goods in the order they go on the vehicle (the last stop first, to the
 * back), each ticked as it is loaded. The ticks stay on the phone, so it works in the yard without signal.
 */
export function LoadScreen({ day, go }: { day: DriverDay; go: Go }) {
  const route = day.route!
  const dimensions = day.settings.capacityDimensions
  const items = loadOrder(route)
  const [loaded, setLoadedIds] = useState<string[]>([])

  useEffect(() => {
    let alive = true
    void loadedStops(route.id).then((ids) => alive && setLoadedIds(ids))
    return () => {
      alive = false
    }
  }, [route.id])

  const tick = (stopId: string) => {
    const next = toggle(loaded, stopId, items)
    setLoadedIds(next)
    void setLoaded(route.id, next)
  }

  const done = items.filter((item) => loaded.includes(item.stop.id)).length
  const percent = items.length ? Math.round((done / items.length) * 100) : 100
  const delivery = load(totals(items, 'delivery'), dimensions)
  const pickup = load(totals(items, 'pickup'), dimensions)
  const complete = items.length > 0 && done === items.length

  return (
    <Screen title="Carga del camión" subtitle={route.vehicleName} onBack={() => go({ name: 'route' })}>
      <div className="card load-summary">
        <div className="route-progress-text">
          <span>
            <strong>{done}</strong> de {items.length} paradas cargadas
          </span>
          <span className="num">{percent}%</span>
        </div>
        <div
          className="meter"
          role="progressbar"
          aria-label="Carga revisada"
          aria-valuemin={0}
          aria-valuemax={items.length}
          aria-valuenow={done}
        >
          <span style={{ width: `${percent}%` }} />
        </div>
        <dl className="load-totals">
          {delivery && (
            <div>
              <dt>Subir en total</dt>
              <dd>{delivery}</dd>
            </div>
          )}
          {pickup && (
            <div>
              <dt>Recoger en la ruta</dt>
              <dd>{pickup}</dd>
            </div>
          )}
        </dl>
        <p className="load-hint">
          Sube primero lo de la <strong>última parada</strong>: así lo de la primera queda a la mano, junto a la puerta.
        </p>
      </div>

      {items.length === 0 ? (
        <div className="card empty">
          <PackageCheck />
          <div>
            <h2>Nada por cargar</h2>
            <p className="muted">Las paradas que quedan no llevan mercancía.</p>
          </div>
        </div>
      ) : (
        <ol className="load-list" aria-label="Orden de carga">
          {items.map(({ position, stop }) => {
            const ticked = loaded.includes(stop.id)
            const goods = load(stop.delivery, dimensions)
            const back = load(stop.pickup, dimensions)
            const refs = stop.orders.map((order) => order.orderRef).filter(Boolean)
            return (
              <li key={stop.id}>
                <button
                  type="button"
                  className={`load-row${ticked ? ' loaded' : ''}`}
                  role="checkbox"
                  aria-checked={ticked}
                  onClick={() => tick(stop.id)}
                >
                  <span className="load-check" aria-hidden>
                    {ticked ? <Check /> : position}
                  </span>
                  <span className="load-text">
                    <span className="load-title">
                      <strong>{stop.customerName}</strong>
                      <span className="load-stop">Parada {stop.sequence}</span>
                    </span>
                    {goods && <span className="load-goods">{goods}</span>}
                    {refs.length > 0 && <span className="load-refs">{refs.join(' · ')}</span>}
                    {back && (
                      <span className="load-back">
                        <Recycle />
                        Recoger: {back}
                      </span>
                    )}
                  </span>
                </button>
              </li>
            )
          })}
        </ol>
      )}

      <SubmitBar>
        {complete ? (
          <button className="lg block" onClick={() => go({ name: 'route' })}>
            <PackageCheck />
            Todo cargado, volver a la ruta
          </button>
        ) : (
          <button className="secondary lg block" onClick={() => go({ name: 'route' })}>
            <Undo2 />
            Volver a la ruta
          </button>
        )}
      </SubmitBar>
    </Screen>
  )
}
