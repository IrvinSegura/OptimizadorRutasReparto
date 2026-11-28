import { Check, ChevronRight, ClipboardCheck, PackageOpen, Play, X } from 'lucide-react'
import { useState } from 'react'
import type { CheckItem, DriverRoute } from '../api/types'
import { Field } from '../components/ui'
import { currentPoint } from '../device/gps'
import { CHECK_ITEMS, odometerDigits } from '../lib/format'
import { useGuarded, useLive } from '../lib/hooks'
import { loadedStops } from '../offline/db'
import { enqueue } from '../offline/sync'
import { loadOrder } from '../route/manifest'
import type { Go } from './navigation'

/** Before leaving: review the load, check the vehicle, note the odometer and start the route. */
export function StartRouteCard({ route, go }: { route: DriverRoute; go: Go }) {
  const [odometer, setOdometer] = useState('')
  // The vehicle check: what the driver marks as not right, and what they add about it
  const [failedChecks, setFailedChecks] = useState<CheckItem[]>([])
  const [checkNotes, setCheckNotes] = useState('')
  const toLoad = loadOrder(route)
  const loaded = useLive(() => loadedStops(route.id), [route.id]) ?? []
  const loadedCount = toLoad.filter((item) => loaded.includes(item.stop.id)).length

  const toggleCheck = (item: CheckItem) =>
    setFailedChecks((current) => (current.includes(item) ? current.filter((one) => one !== item) : [...current, item]))

  const { busy, guarded } = useGuarded()
  const start = guarded(async () => {
    const point = await currentPoint()
    // The check goes first: the office sees how the truck left before it sees it on the street
    await enqueue({
      kind: 'CHECK_VEHICLE',
      routeId: route.id,
      failedChecks,
      notes: failedChecks.length > 0 && checkNotes.trim() ? checkNotes.trim() : null,
    })
    await enqueue({
      kind: 'START_ROUTE',
      routeId: route.id,
      odometerKm: odometer ? Number(odometer) : null,
      latitude: point?.latitude,
      longitude: point?.longitude,
    })
  })

  return (
    <div className="card stack start-card">
      <div>
        <h2>Listo para salir</h2>
        <p className="muted">Al iniciar, la oficina y tus clientes verán que vas en camino.</p>
      </div>
      {toLoad.length > 0 && (
        <button className="secondary block load-entry" onClick={() => go({ name: 'load' })}>
          <PackageOpen />
          <span className="grow">Revisar la carga</span>
          <span className={`load-entry-count${loadedCount === toLoad.length ? ' complete' : ''}`}>
            {loadedCount}/{toLoad.length}
          </span>
          <ChevronRight />
        </button>
      )}
      <div className="stack-tight vehicle-check">
        <h3>
          <ClipboardCheck />
          Revisión del vehículo
        </h3>
        <p className="muted">Toca lo que no esté bien; lo demás queda como revisado.</p>
        <div className="choices cols-2">
          {(Object.keys(CHECK_ITEMS) as CheckItem[]).map((item) => (
            <button
              key={item}
              type="button"
              className={failedChecks.includes(item) ? 'selected check-failed' : ''}
              aria-pressed={failedChecks.includes(item)}
              onClick={() => toggleCheck(item)}
            >
              {failedChecks.includes(item) ? <X /> : <Check />}
              {CHECK_ITEMS[item]}
            </button>
          ))}
        </div>
        {failedChecks.length > 0 && (
          <Field label="¿Qué encontraste? (opcional)">
            <textarea
              rows={2}
              maxLength={500}
              placeholder="Ej. luz trasera fundida"
              value={checkNotes}
              onChange={(event) => setCheckNotes(event.target.value)}
            />
          </Field>
        )}
        {failedChecks.length > 0 && <p className="muted">La oficina recibirá una alerta con lo que marcaste.</p>}
      </div>
      <Field label="Kilometraje al salir (opcional)">
        <input
          inputMode="numeric"
          placeholder="Ej. 48250"
          value={odometer}
          onChange={(event) => setOdometer(odometerDigits(event.target.value))}
        />
      </Field>
      <button className="lg block" disabled={busy} onClick={() => void start()}>
        <Play />
        Iniciar ruta
      </button>
    </div>
  )
}
