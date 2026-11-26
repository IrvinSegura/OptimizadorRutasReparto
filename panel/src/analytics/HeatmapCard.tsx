import { useQuery } from '@tanstack/react-query'
import { LngLatBounds, Popup, type GeoJSONSource, type MapLayerMouseEvent } from 'maplibre-gl'
import { Flame } from 'lucide-react'
import { useEffect, useRef } from 'react'
import { analytics } from '../api/endpoints'
import type { HeatKind, Heatmap } from '../api/types'
import { ErrorMessage } from '../components/ui'
import { useMap } from '../lib/use-map'
import { integer } from '../lib/format'
import type { Period } from './period'
import { tr } from '../lib/i18n'

const KINDS: { kind: HeatKind; label: string; noun: [string, string] }[] = [
  { kind: 'DELIVERIES', label: tr('Entregas', 'Deliveries'), noun: [tr('entrega', 'delivery'), tr('entregas', 'deliveries')] },
  {
    kind: 'FAILURES',
    label: tr('No entregadas', 'Not delivered'),
    noun: [tr('visita sin entregar', 'visit not delivered'), tr('visitas sin entregar', 'visits not delivered')],
  },
  { kind: 'LATE', label: tr('Tarde', 'Late'), noun: [tr('entrega tarde', 'late delivery'), tr('entregas tarde', 'late deliveries')] },
]

// One hue, light to dark: the sequential ramp, from its 200 step so the lightest still reads on the light map
const RAMP = ['#9ec5f4', '#6da7ec', '#3987e5', '#256abf', '#184f95', '#0d366b']

// Below this zoom the cells blend into a heat surface; from it on each cell is a dot you can point at
const DOTS_FROM_ZOOM = 13

const EMPTY: GeoJSON.FeatureCollection = { type: 'FeatureCollection', features: [] }

function collection(heatmap: Heatmap): GeoJSON.FeatureCollection {
  return {
    type: 'FeatureCollection',
    features: heatmap.cells.map((cell) => ({
      type: 'Feature',
      geometry: { type: 'Point', coordinates: [cell.longitude, cell.latitude] },
      properties: { count: cell.count, weight: heatmap.max > 0 ? cell.count / heatmap.max : 0 },
    })),
  }
}

/** Where the deliveries, the failed visits or the late ones happened in the period. */
export function HeatmapCard({ period, kind, onKind }: { period: Period; kind: HeatKind; onKind: (kind: HeatKind) => void }) {
  const container = useRef<HTMLDivElement>(null)
  const map = useMap(container)
  const heat = useQuery({
    queryKey: ['analytics', 'heatmap', period.from, period.to, kind],
    queryFn: () => analytics.heatmap(period.from, period.to, kind),
    placeholderData: (previous) => previous,
  })
  const current = KINDS.find((entry) => entry.kind === kind)!
  const nounRef = useRef(current.noun)
  nounRef.current = current.noun

  useEffect(() => {
    if (!map) {
      return
    }
    // The map sits in a long page: the wheel scrolls the page, Ctrl + wheel zooms the map
    map.cooperativeGestures.enable()
    map.addSource('heat', { type: 'geojson', data: EMPTY })
    map.addLayer({
      id: 'heat',
      type: 'heatmap',
      source: 'heat',
      maxzoom: DOTS_FROM_ZOOM + 1,
      paint: {
        'heatmap-weight': ['max', 0.3, ['get', 'weight']],
        'heatmap-intensity': ['interpolate', ['linear'], ['zoom'], 9, 1.4, DOTS_FROM_ZOOM, 2.4],
        'heatmap-radius': ['interpolate', ['linear'], ['zoom'], 9, 14, DOTS_FROM_ZOOM, 30],
        'heatmap-color': [
          'interpolate',
          ['linear'],
          ['heatmap-density'],
          0,
          'rgba(158, 197, 244, 0)',
          0.05,
          RAMP[0],
          0.3,
          RAMP[1],
          0.5,
          RAMP[2],
          0.7,
          RAMP[3],
          0.85,
          RAMP[4],
          1,
          RAMP[5],
        ],
        'heatmap-opacity': ['interpolate', ['linear'], ['zoom'], DOTS_FROM_ZOOM - 0.5, 0.85, DOTS_FROM_ZOOM + 1, 0],
      },
    })
    map.addLayer({
      id: 'heat-cells',
      type: 'circle',
      source: 'heat',
      minzoom: DOTS_FROM_ZOOM - 0.5,
      paint: {
        'circle-radius': ['interpolate', ['linear'], ['get', 'weight'], 0, 5, 1, 11],
        'circle-color': ['step', ['get', 'weight'], RAMP[0], 0.2, RAMP[1], 0.4, RAMP[2], 0.6, RAMP[3], 0.8, RAMP[4], 0.95, RAMP[5]],
        'circle-stroke-color': '#ffffff',
        'circle-stroke-width': 2,
        'circle-opacity': ['interpolate', ['linear'], ['zoom'], DOTS_FROM_ZOOM - 0.5, 0, DOTS_FROM_ZOOM, 1],
        'circle-stroke-opacity': ['interpolate', ['linear'], ['zoom'], DOTS_FROM_ZOOM - 0.5, 0, DOTS_FROM_ZOOM, 1],
      },
    })
    const popup = new Popup({ closeButton: false, closeOnClick: false, offset: 10 })
    const show = (event: MapLayerMouseEvent) => {
      const count = Number(event.features?.[0]?.properties?.count ?? 0)
      const [one, many] = nounRef.current
      const element = document.createElement('strong')
      element.textContent = `${integer(count)} ${count === 1 ? one : many}`
      map.getCanvas().style.cursor = 'pointer'
      popup.setLngLat(event.lngLat).setDOMContent(element).addTo(map)
    }
    map.on('mousemove', 'heat-cells', show)
    map.on('mouseleave', 'heat-cells', () => {
      map.getCanvas().style.cursor = ''
      popup.remove()
    })
    return () => {
      popup.remove()
    }
  }, [map])

  // New cells: draw them and frame them, unless only the kind changed over the same area
  const framed = useRef<string | null>(null)
  useEffect(() => {
    if (!map || !heat.data) {
      return
    }
    ;(map.getSource('heat') as GeoJSONSource | undefined)?.setData(collection(heat.data))
    const key = `${period.from}/${period.to}`
    if (heat.data.cells.length > 0 && framed.current !== key) {
      framed.current = key
      const bounds = new LngLatBounds()
      heat.data.cells.forEach((cell) => bounds.extend([cell.longitude, cell.latitude]))
      map.fitBounds(bounds, { padding: 48, maxZoom: 13, duration: 0 })
    }
  }, [map, heat.data, period.from, period.to])

  const total = heat.data?.total ?? 0
  return (
    <section className="card flush results-heat">
      <div className="card-header">
        <div>
          <h2>
            <Flame /> {tr('Mapa de calor', 'Heat map')}
          </h2>
          <p>
            {heat.data
              ? tr(
                  `${integer(total)} ${total === 1 ? current.noun[0] : current.noun[1]} en el periodo. Acerca el mapa (Ctrl + rueda) para ver cuántas hubo en cada punto.`,
                  `${integer(total)} ${total === 1 ? current.noun[0] : current.noun[1]} in the period. Zoom the map (Ctrl + scroll) to see how many there were at each point.`,
                )
              : tr('Dónde se concentran las visitas del periodo.', 'Where the period’s visits are concentrated.')}
          </p>
        </div>
        <div className="segmented" role="group" aria-label={tr('Qué mostrar en el mapa', 'What to show on the map')}>
          {KINDS.map((entry) => (
            <button key={entry.kind} type="button" aria-pressed={entry.kind === kind} onClick={() => onKind(entry.kind)}>
              {entry.label}
            </button>
          ))}
        </div>
      </div>
      {heat.error && (
        <div className="card-body">
          <ErrorMessage error={heat.error} />
        </div>
      )}
      <div className="results-map">
        <div ref={container} className="results-map-canvas" aria-label={`${tr('Mapa de calor', 'Heat map')}: ${current.label}`} />
        {heat.data && heat.data.cells.length === 0 && (
          <div className="results-map-empty">{tr(`Sin ${current.noun[1]} en este periodo.`, `No ${current.noun[1]} in this period.`)}</div>
        )}
        {heat.data && heat.data.max > 0 && (
          <div className="results-map-scale">
            <span>{tr('Menos', 'Fewer')}</span>
            <i aria-hidden />
            <span>{tr(`Más (${integer(heat.data.max)} en un punto)`, `More (${integer(heat.data.max)} at one point)`)}</span>
          </div>
        )}
      </div>
    </section>
  )
}
