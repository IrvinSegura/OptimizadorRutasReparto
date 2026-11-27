import type { Feature, FeatureCollection } from 'geojson'
import { LngLatBounds, Marker, Popup, type GeoJSONSource, type MapLayerMouseEvent } from 'maplibre-gl'
import { useEffect, useRef } from 'react'
import type { RouteDetail, RouteTracking, StopStatus, VehiclePosition } from '../api/types'
import { useMap } from '../lib/use-map'
import { STOP_STATUS } from '../lib/labels'
import { tr } from '../lib/i18n'
import './live-map.css'

const EMPTY: FeatureCollection = { type: 'FeatureCollection', features: [] }

// A position older than this means the phone stopped sending: no signal, or the app closed
export const STALE_MS = 5 * 60_000

const STOP_COLORS: Record<StopStatus, string> = {
  PENDING: '#8c959f',
  ARRIVED: '#0969da',
  DELIVERED: '#1a7f37',
  PARTIALLY_DELIVERED: '#9a6700',
  FAILED: '#d1242f',
  SKIPPED: '#bf8700',
  CANCELLED: '#d0d7de',
}

export function isStale(position: VehiclePosition, now = Date.now()): boolean {
  return !position.recordedAt || now - new Date(position.recordedAt).getTime() > STALE_MS
}

/**
 * Every truck of the day where its phone last saw it; the selected route also shows its stops, the planned line and
 * the path actually driven.
 */
export function LiveMap({
  positions,
  selected,
  detail,
  trace,
  onSelect,
}: {
  positions: VehiclePosition[]
  selected: string | null
  detail: RouteDetail | undefined
  trace: RouteTracking | undefined
  onSelect: (routeId: string) => void
}) {
  const container = useRef<HTMLDivElement>(null)
  const map = useMap(container)
  const markers = useRef(new Map<string, Marker>())
  const fittedDay = useRef(false)
  const fittedRoute = useRef<string | null>(null)
  const onSelectRef = useRef(onSelect)
  useEffect(() => {
    onSelectRef.current = onSelect
  }, [onSelect])

  useEffect(() => {
    if (!map) {
      return
    }
    map.addSource('planned', { type: 'geojson', data: EMPTY })
    map.addSource('actual', { type: 'geojson', data: EMPTY })
    map.addSource('stops', { type: 'geojson', data: EMPTY })
    map.addLayer({
      id: 'planned',
      type: 'line',
      source: 'planned',
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': '#8c959f', 'line-width': 4, 'line-dasharray': [1.5, 1.5] },
    })
    map.addLayer({
      id: 'actual',
      type: 'line',
      source: 'actual',
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': '#1f6feb', 'line-width': 5 },
    })
    map.addLayer({
      id: 'stops',
      type: 'circle',
      source: 'stops',
      paint: {
        'circle-radius': 10,
        'circle-color': ['get', 'color'],
        'circle-stroke-color': ['case', ['get', 'late'], '#d1242f', '#ffffff'],
        'circle-stroke-width': ['case', ['get', 'late'], 3, 2],
      },
    })
    map.addLayer({
      id: 'stop-numbers',
      type: 'symbol',
      source: 'stops',
      layout: {
        'text-field': ['to-string', ['get', 'sequence']],
        'text-font': ['Noto Sans Bold'],
        'text-size': 11,
        'text-allow-overlap': true,
      },
      paint: { 'text-color': '#ffffff' },
    })
    const popup = new Popup({ closeButton: false, offset: 12 })
    const describe = (event: MapLayerMouseEvent) => {
      const props = event.features?.[0]?.properties as Record<string, string> | undefined
      if (!props) {
        return
      }
      const element = document.createElement('div')
      const title = document.createElement('strong')
      title.textContent = props.title
      const body = document.createElement('div')
      body.textContent = props.body
      element.append(title, body)
      popup.setLngLat(event.lngLat).setDOMContent(element).addTo(map)
    }
    map.on('click', 'stops', describe)
    map.on('mouseenter', 'stops', () => (map.getCanvas().style.cursor = 'pointer'))
    map.on('mouseleave', 'stops', () => (map.getCanvas().style.cursor = ''))
    return () => {
      popup.remove()
    }
  }, [map])

  // Trucks: one marker each, moved in place as positions arrive
  useEffect(() => {
    if (!map) {
      return
    }
    const seen = new Set<string>()
    const now = Date.now()
    for (const position of positions) {
      if (position.latitude === null || position.longitude === null) {
        continue
      }
      seen.add(position.routeId)
      let marker = markers.current.get(position.routeId)
      if (!marker) {
        const element = document.createElement('button')
        element.type = 'button'
        element.className = 'truck-marker'
        element.addEventListener('click', () => onSelectRef.current(position.routeId))
        marker = new Marker({ element }).setLngLat([position.longitude, position.latitude]).addTo(map)
        markers.current.set(position.routeId, marker)
      }
      marker.setLngLat([position.longitude, position.latitude])
      const element = marker.getElement()
      element.textContent = position.vehicleName.slice(0, 12)
      element.classList.toggle('stale', isStale(position, now))
      element.classList.toggle('selected', position.routeId === selected)
      element.title = `${position.vehicleName} · ${position.driverName ?? tr('sin chofer', 'no driver')}`
    }
    for (const [routeId, marker] of markers.current) {
      if (!seen.has(routeId)) {
        marker.remove()
        markers.current.delete(routeId)
      }
    }
    if (!fittedDay.current && seen.size > 0) {
      const bounds = new LngLatBounds()
      positions.forEach((p) => p.latitude !== null && p.longitude !== null && bounds.extend([p.longitude, p.latitude]))
      map.fitBounds(bounds, { padding: 64, maxZoom: 13, duration: 0 })
      fittedDay.current = true
    }
  }, [map, positions, selected])

  useEffect(
    () => () => {
      markers.current.forEach((marker) => marker.remove())
      markers.current.clear()
    },
    [],
  )

  // The selected route: its stops by status, the plan and the path
  useEffect(() => {
    if (!map) {
      return
    }
    const etas = new Map((trace?.stops ?? []).map((stop) => [stop.stopId, stop]))
    const stops: Feature[] = (detail?.stops ?? [])
      .filter((stop) => stop.status !== 'CANCELLED')
      .map((stop) => ({
        type: 'Feature',
        properties: {
          sequence: stop.sequence,
          color: STOP_COLORS[stop.status],
          late: etas.get(stop.id)?.late ?? false,
          title: `${stop.sequence}. ${stop.customerName}`,
          body: STOP_STATUS[stop.status],
        },
        geometry: { type: 'Point', coordinates: [stop.point.longitude, stop.point.latitude] },
      }))
    const line = (points: { latitude: number; longitude: number }[]): FeatureCollection => ({
      type: 'FeatureCollection',
      features:
        points.length > 1
          ? [{ type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: points.map((p) => [p.longitude, p.latitude]) } }]
          : [],
    })
    ;(map.getSource('stops') as GeoJSONSource | undefined)?.setData({ type: 'FeatureCollection', features: stops })
    ;(map.getSource('planned') as GeoJSONSource | undefined)?.setData(line(trace?.plannedLine ?? []))
    ;(map.getSource('actual') as GeoJSONSource | undefined)?.setData(line(trace?.actualLine ?? []))

    if (detail && fittedRoute.current !== detail.summary.id) {
      const bounds = new LngLatBounds()
      bounds.extend([detail.depot.longitude, detail.depot.latitude])
      if (detail.returnDepot) {
        bounds.extend([detail.returnDepot.longitude, detail.returnDepot.latitude])
      }
      detail.stops.forEach((stop) => bounds.extend([stop.point.longitude, stop.point.latitude]))
      map.fitBounds(bounds, { padding: 64, maxZoom: 14, duration: 400 })
      fittedRoute.current = detail.summary.id
    }
  }, [map, detail, trace])

  return <div ref={container} className="map" />
}
