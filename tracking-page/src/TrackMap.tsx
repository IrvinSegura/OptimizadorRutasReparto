import { LngLatBounds, Map as MapLibreMap, Marker, setWorkerUrl } from 'maplibre-gl'
import 'maplibre-gl/dist/maplibre-gl.css'
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?url'
import { useEffect, useRef, useState } from 'react'
import type { GeoPoint } from './api'

// MapLibre finds its worker next to its own module, which Vite moves when it bundles it; give it the real file
setWorkerUrl(workerUrl)

// OpenFreeMap: OpenStreetMap vector tiles with no key and no request limits
const STYLE = 'https://tiles.openfreemap.org/styles/positron'

function markerElement(className: string, html: string): HTMLElement {
  const element = document.createElement('div')
  element.className = className
  element.innerHTML = html
  return element
}

const HOME_ICON =
  '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 10.5 12 3l9 7.5"/><path d="M5 9.5V21h14V9.5"/></svg>'
const TRUCK_ICON =
  '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M14 18V6a2 2 0 0 0-2-2H4a2 2 0 0 0-2 2v11a1 1 0 0 0 1 1h2"/><path d="M15 18H9"/><path d="M19 18h2a1 1 0 0 0 1-1v-3.65a1 1 0 0 0-.22-.62l-3.48-4.35A1 1 0 0 0 17.52 8H14"/><circle cx="17" cy="18" r="2"/><circle cx="7" cy="18" r="2"/></svg>'

/**
 * The customer's place and, while it is coming there, the truck. The view keeps both in sight.
 */
export function TrackMap({ destination, vehicle }: { destination: GeoPoint; vehicle: GeoPoint | null }) {
  const container = useRef<HTMLDivElement>(null)
  const [map, setMap] = useState<MapLibreMap | null>(null)
  const truck = useRef<Marker | null>(null)

  useEffect(() => {
    if (!container.current) {
      return
    }
    const instance = new MapLibreMap({
      container: container.current,
      style: STYLE,
      center: [destination.longitude, destination.latitude],
      zoom: 14,
      attributionControl: { compact: true },
      // A phone scrolling the page should not be caught by the map
      cooperativeGestures: true,
    })
    new Marker({ element: markerElement('pin pin-home', HOME_ICON) })
      .setLngLat([destination.longitude, destination.latitude])
      .addTo(instance)
    instance.on('load', () => {
      // The compact credits start open and would cover the store on a phone; the "i" button still opens them
      const credits = container.current?.querySelector('.maplibregl-ctrl-attrib')
      credits?.classList.remove('maplibregl-compact-show')
      credits?.removeAttribute('open')
      setMap(instance)
    })
    return () => {
      setMap(null)
      truck.current = null
      instance.remove()
    }
    // The destination does not change for a link
  }, [destination.latitude, destination.longitude])

  useEffect(() => {
    if (!map) {
      return
    }
    if (!vehicle) {
      truck.current?.remove()
      truck.current = null
      map.easeTo({ center: [destination.longitude, destination.latitude], zoom: 14 })
      return
    }
    const position: [number, number] = [vehicle.longitude, vehicle.latitude]
    if (truck.current) {
      truck.current.setLngLat(position)
    } else {
      truck.current = new Marker({ element: markerElement('pin pin-truck', TRUCK_ICON) }).setLngLat(position).addTo(map)
    }
    const bounds = new LngLatBounds(position, position).extend([destination.longitude, destination.latitude])
    map.fitBounds(bounds, { padding: 56, maxZoom: 15, duration: 800 })
  }, [map, vehicle, destination.latitude, destination.longitude])

  return <div ref={container} className="map" role="img" aria-label="Mapa de tu entrega" />
}
