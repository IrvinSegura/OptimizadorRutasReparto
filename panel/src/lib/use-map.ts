import { Map as MapLibreMap, NavigationControl, setWorkerUrl } from 'maplibre-gl'
import 'maplibre-gl/dist/maplibre-gl.css'
import workerUrl from 'maplibre-gl/dist/maplibre-gl-worker.mjs?url'
import { useEffect, useState, type RefObject } from 'react'
import { tr } from './i18n'

// MapLibre finds its worker next to its own module, which Vite moves when it bundles it; give it the real file
setWorkerUrl(workerUrl)

// OpenFreeMap: OpenStreetMap vector tiles with no key and no request limits
export const MAP_STYLE = 'https://tiles.openfreemap.org/styles/positron'

// Monterrey, where the example data lives, until the page knows better
export const DEFAULT_CENTER: [number, number] = [-100.31, 25.68]

// MapLibre's own words (controls and the hint of maps that only zoom with Ctrl), in the panel's language
const MAP_LOCALE = {
  'NavigationControl.ZoomIn': tr('Acercar', 'Zoom in'),
  'NavigationControl.ZoomOut': tr('Alejar', 'Zoom out'),
  'NavigationControl.ResetBearing': tr('Volver al norte', 'Reset north'),
  'FullscreenControl.Enter': tr('Pantalla completa', 'Full screen'),
  'FullscreenControl.Exit': tr('Salir de pantalla completa', 'Exit full screen'),
  'GeolocateControl.FindMyLocation': tr('Mi ubicación', 'My location'),
  'AttributionControl.ToggleAttribution': tr('Créditos del mapa', 'Map credits'),
  'CooperativeGesturesHandler.WindowsHelpText': tr('Usa Ctrl + rueda para acercar el mapa', 'Use Ctrl + scroll to zoom the map'),
  'CooperativeGesturesHandler.MacHelpText': tr('Usa ⌘ + rueda para acercar el mapa', 'Use ⌘ + scroll to zoom the map'),
  'CooperativeGesturesHandler.MobileHelpText': tr('Usa dos dedos para mover el mapa', 'Use two fingers to move the map'),
}

/**
 * A MapLibre map in the given element, ready once its style loaded; removed with the component.
 */
export function useMap(container: RefObject<HTMLDivElement | null>, center = DEFAULT_CENTER, zoom = 10) {
  const [map, setMap] = useState<MapLibreMap | null>(null)

  useEffect(() => {
    if (!container.current) {
      return
    }
    const instance = new MapLibreMap({
      container: container.current,
      style: MAP_STYLE,
      center,
      zoom,
      attributionControl: { compact: true },
      locale: MAP_LOCALE,
    })
    instance.addControl(new NavigationControl({ showCompass: false }), 'top-right')
    instance.on('load', () => setMap(instance))
    return () => {
      setMap(null)
      instance.remove()
    }
    // The map is created once; later center changes go through map.flyTo
  }, [container])

  return map
}
