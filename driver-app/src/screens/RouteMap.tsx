import { LngLatBounds, Map as MapLibreMap, Marker, setWorkerUrl, type GeoJSONSource } from 'maplibre-gl'
import 'maplibre-gl/dist/maplibre-gl.css'
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?url'
import { ChevronRight, CloudCheck, CloudDownload, LocateFixed, Navigation, WifiOff } from 'lucide-react'
import { useEffect, useMemo, useRef, useState } from 'react'
import { Screen, StatusBadge } from '../components/ui'
import { expectedArrival, useEtas } from '../route/etas'
import { time, windows } from '../lib/format'
import { lastPosition, onPosition } from '../device/gps'
import { savedMap } from '../offline/db'
import { useLive } from '../lib/hooks'
import { isOpen, nextStop } from '../offline/local'
import { areaKey, MAP_STYLE } from '../offline/map-cache'
import type { DriverDay, Stop } from '../api/types'
import type { Go } from './navigation'

// MapLibre finds its worker next to its own module, which Vite moves when it bundles it; give it the real file
setWorkerUrl(workerUrl)

// OpenFreeMap: OpenStreetMap vector tiles with no key and no request limits. The route's area is saved on the phone
// (mapCache.ts), so the map also shows without signal once the route downloaded with it
const STYLE = MAP_STYLE

function element(className: string, text: string): HTMLElement {
  const node = document.createElement('button')
  node.type = 'button'
  node.className = className
  node.textContent = text
  return node
}

function mapsLink(stop: Stop): string {
  return `https://www.google.com/maps/dir/?api=1&destination=${stop.point.latitude},${stop.point.longitude}`
}

/**
 * The whole route on one map: the base, every stop numbered in order and colored by how it went, the line through
 * the ones still to visit, and where the phone is. Tapping a stop shows it below the map.
 */
export function RouteMapScreen({ day, go }: { day: DriverDay; go: Go }) {
  const route = day.route!
  const container = useRef<HTMLDivElement>(null)
  const [map, setMap] = useState<MapLibreMap | null>(null)
  const [selected, setSelected] = useState<string | null>(() => nextStop(day)?.id ?? null)
  const [tilesFailed, setTilesFailed] = useState(false)
  const me = useRef<Marker | null>(null)
  const markers = useRef<Marker[]>([])
  const next = nextStop(day)

  // The line joins the stops still to visit in order and back to the base; before leaving it starts at the base.
  // Straight lines: the phone has no street routing offline, Google Maps or Waze give the way
  const path = useMemo(() => {
    const open = route.stops.filter(isOpen).sort((a, b) => a.sequence - b.sequence)
    const start = route.status === 'ASSIGNED' ? [route.depot] : []
    const end = route.returnDepot ?? route.depot
    return [...start, ...open.map((stop) => stop.point), end].map((point) => [point.longitude, point.latitude])
  }, [route])

  useEffect(() => {
    if (!container.current) {
      return
    }
    const instance = new MapLibreMap({
      container: container.current,
      style: STYLE,
      center: [route.depot.longitude, route.depot.latitude],
      zoom: 12,
      attributionControl: { compact: true },
    })
    instance.on('error', () => setTilesFailed(!navigator.onLine))
    instance.on('load', () => {
      instance.addSource('path', {
        type: 'geojson',
        data: { type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: [] } },
      })
      instance.addLayer({
        id: 'path',
        type: 'line',
        source: 'path',
        layout: { 'line-join': 'round', 'line-cap': 'round' },
        paint: { 'line-color': '#1a56db', 'line-width': 3, 'line-opacity': 0.75, 'line-dasharray': [2, 1.5] },
      })
      setMap(instance)
    })
    const bounds = new LngLatBounds()
    bounds.extend([route.depot.longitude, route.depot.latitude])
    if (route.returnDepot) {
      bounds.extend([route.returnDepot.longitude, route.returnDepot.latitude])
    }
    route.stops.forEach((stop) => bounds.extend([stop.point.longitude, stop.point.latitude]))
    instance.fitBounds(bounds, { padding: 48, maxZoom: 15, duration: 0 })
    return () => {
      setMap(null)
      me.current = null
      markers.current = []
      instance.remove()
    }
    // The map is built once per route; stops and line are updated below
  }, [route.id])

  // Stops: numbered, colored by status, the selected one larger
  useEffect(() => {
    if (!map) {
      return
    }
    markers.current.forEach((marker) => marker.remove())
    const depot = new Marker({ element: element('map-pin depot', 'B') })
      .setLngLat([route.depot.longitude, route.depot.latitude])
      .addTo(map)
    // A route that ends at another base shows it too, marked F (fin)
    const end = route.returnDepot
      ? [new Marker({ element: element('map-pin depot', 'F') }).setLngLat([route.returnDepot.longitude, route.returnDepot.latitude]).addTo(map)]
      : []
    markers.current = [
      depot,
      ...end,
      ...route.stops.map((stop) => {
        const pin = element(
          `map-pin status-${stop.status.toLowerCase()}${stop.id === selected ? ' selected' : ''}${stop.id === next?.id ? ' next' : ''}`,
          String(stop.sequence),
        )
        pin.setAttribute('aria-label', `Parada ${stop.sequence}: ${stop.customerName}`)
        pin.addEventListener('click', () => setSelected(stop.id))
        return new Marker({ element: pin }).setLngLat([stop.point.longitude, stop.point.latitude]).addTo(map)
      }),
    ]
    ;(map.getSource('path') as GeoJSONSource | undefined)?.setData({
      type: 'Feature',
      properties: {},
      geometry: { type: 'LineString', coordinates: path },
    })
  }, [map, route, selected, next?.id, path])

  // Where the phone is, as the GPS moves
  useEffect(() => {
    if (!map) {
      return
    }
    const place = (position: { latitude: number; longitude: number }) => {
      const at: [number, number] = [position.longitude, position.latitude]
      if (me.current) {
        me.current.setLngLat(at)
      } else {
        const dot = document.createElement('span')
        dot.className = 'map-me'
        me.current = new Marker({ element: dot }).setLngLat(at).addTo(map)
      }
    }
    const known = lastPosition()
    if (known) {
      place(known)
    }
    return onPosition(place)
  }, [map])

  const centerOnMe = () => {
    const known = lastPosition()
    if (map && known) {
      map.easeTo({ center: [known.longitude, known.latitude], zoom: 15 })
    }
  }

  const saved = useLive(savedMap, [])
  const offlineReady = saved?.area === areaKey(route)

  const stop = route.stops.find((candidate) => candidate.id === selected) ?? null
  const tz = day.settings.timeZone
  const etas = useEtas()
  return (
    <Screen title="Mapa de la ruta" subtitle={route.vehicleName} onBack={() => go({ name: 'route' })} backLabel="Ruta" width="wide">
      <div className="route-map-wrap">
        <div ref={container} className="route-map" role="region" aria-label="Mapa con las paradas de la ruta" />
        <button type="button" className="icon-button map-locate" onClick={centerOnMe} aria-label="Centrar en mi ubicación">
          <LocateFixed />
        </button>
        {tilesFailed && !offlineReady && (
          <p className="map-offline">
            <WifiOff />
            Sin señal: el mapa se ve cuando vuelva. Las paradas siguen en la lista.
          </p>
        )}
      </div>
      <p className={`map-saved${offlineReady ? ' ready' : ''}`} role="status">
        {offlineReady ? <CloudCheck /> : <CloudDownload />}
        {offlineReady
          ? 'Mapa guardado en el teléfono: se ve aunque no haya señal.'
          : 'Guardando el mapa de tu ruta para usarlo sin señal…'}
      </p>
      {stop && (
        <div className="card map-stop">
          <div className="map-stop-head">
            <span className="sequence" aria-hidden>
              {stop.sequence}
            </span>
            <div className="grow">
              <strong>{stop.customerName}</strong>
              {stop.address && <small className="muted">{stop.address}</small>}
            </div>
            <StatusBadge status={stop.status} />
          </div>
          <p className="muted map-stop-time">
            Llegada {time(expectedArrival(stop, etas), tz)} · Recibe {windows(stop.windows)}
          </p>
          <div className="quick-actions">
            <a className="button secondary" href={mapsLink(stop)} target="_blank" rel="noreferrer">
              <Navigation />
              Navegar
            </a>
            <button onClick={() => go({ name: 'stop', stopId: stop.id })}>
              Ver parada
              <ChevronRight />
            </button>
          </div>
        </div>
      )}
    </Screen>
  )
}
