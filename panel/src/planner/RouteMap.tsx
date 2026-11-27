import type { Feature, FeatureCollection } from 'geojson'
import {
  Marker,
  Popup,
  type GeoJSONSource,
  type MapLayerMouseEvent,
  type MapLayerTouchEvent,
  type MapMouseEvent,
  type MapTouchEvent,
} from 'maplibre-gl'
import { useEffect, useRef } from 'react'
import type { RouteGeometry, ScenarioDetail } from '../api/types'
import { useMap } from '../lib/use-map'
import { clock } from '../lib/format'
import { dropTarget, type DropHint, type DropTarget, type LngLat } from './drag-drop'
import { boundsOf, lineOf, type RouteView } from './plan'
import './drag.css'
import { tr } from '../lib/i18n'

const EMPTY: FeatureCollection = { type: 'FeatureCollection', features: [] }

// A press that moves less than this is a click: it shows the stop instead of dragging it
const DRAG_THRESHOLD_PX = 5

/** Dragging stops onto routes, for a draft the person can change. */
export interface StopDrag {
  /** A stop started moving: time to work out what each place would do */
  onStart: (visitId: string) => void
  /** What the label by the pointer says over that target */
  hint: (target: DropTarget | null) => DropHint
  /** Let go over a target, or nowhere (null) */
  onEnd: (visitId: string, target: DropTarget | null) => void
}

interface DragSession {
  visitId: string
  color: string
  origin: { x: number; y: number }
  moved: boolean
  target: DropTarget | null
  pointer: { x: number; y: number }
  at: LngLat
}

/**
 * Every route in its color with numbered stops, the depots, and the stops left out in grey. Selecting a route fades
 * the others. With `drag`, stops and the ones left out can be dragged onto a route: a dashed detour shows where it
 * would go and a label what the plan would gain or lose.
 */
export function RouteMap({
  detail,
  routes,
  geometry,
  selected,
  onSelect,
  drag,
}: {
  detail: ScenarioDetail
  routes: RouteView[]
  geometry: RouteGeometry[] | undefined
  selected: string | null
  onSelect: (vehicleId: string | null) => void
  drag?: StopDrag
}) {
  const container = useRef<HTMLDivElement>(null)
  const map = useMap(container)
  const fitted = useRef(false)
  const depotMarkers = useRef<Marker[]>([])

  // The latest props without re-registering the map's listeners
  const onSelectRef = useRef(onSelect)
  const dragRef = useRef(drag)
  const routesRef = useRef(routes)
  const detailRef = useRef(detail)
  const session = useRef<DragSession | null>(null)
  const hintElement = useRef<HTMLDivElement | null>(null)
  useEffect(() => {
    onSelectRef.current = onSelect
    dragRef.current = drag
    routesRef.current = routes
    detailRef.current = detail
  }, [onSelect, drag, routes, detail])

  // The label follows the pointer; its text changes when the pointer moves or the figures arrive
  const showHint = () => {
    const element = hintElement.current
    const current = session.current
    const hint = current?.moved ? dragRef.current?.hint(current.target) : undefined
    if (!element || !current || !hint) {
      if (element) {
        element.hidden = true
      }
      return
    }
    element.hidden = false
    element.dataset.tone = hint.tone
    element.replaceChildren()
    const title = document.createElement('strong')
    title.textContent = hint.title
    element.append(title)
    if (hint.detail) {
      const body = document.createElement('span')
      body.textContent = hint.detail
      element.append(body)
    }
    element.style.transform = `translate(${current.pointer.x + 16}px, ${current.pointer.y + 16}px)`
  }
  const showHintRef = useRef(showHint)
  useEffect(() => {
    showHintRef.current = showHint
    showHint()
  })

  // Sources and layers, once the style is ready
  useEffect(() => {
    if (!map) {
      return
    }
    map.addSource('routes', { type: 'geojson', data: EMPTY })
    map.addSource('stops', { type: 'geojson', data: EMPTY })
    map.addSource('unassigned', { type: 'geojson', data: EMPTY })
    map.addSource('drag', { type: 'geojson', data: EMPTY })
    map.addLayer({
      id: 'routes-casing',
      type: 'line',
      source: 'routes',
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': '#ffffff', 'line-width': 7, 'line-opacity': ['get', 'opacity'] },
    })
    map.addLayer({
      id: 'routes',
      type: 'line',
      source: 'routes',
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': ['get', 'color'], 'line-width': 4, 'line-opacity': ['get', 'opacity'] },
    })
    map.addLayer({
      id: 'unassigned',
      type: 'circle',
      source: 'unassigned',
      paint: {
        'circle-radius': 7,
        'circle-color': '#8c959f',
        // Red only once a plan left them out; before optimizing they are just the day's stops
        'circle-stroke-color': ['case', ['get', 'leftOut'], '#d1242f', '#ffffff'],
        'circle-stroke-width': 2,
      },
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
        'circle-opacity': ['get', 'opacity'],
        'circle-stroke-opacity': ['get', 'opacity'],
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
      paint: { 'text-color': '#ffffff', 'text-opacity': ['get', 'opacity'] },
    })
    // The stop being dragged and the detour it would make
    map.addLayer({
      id: 'drag-detour',
      type: 'line',
      source: 'drag',
      filter: ['==', ['geometry-type'], 'LineString'],
      layout: { 'line-join': 'round', 'line-cap': 'round' },
      paint: { 'line-color': ['get', 'color'], 'line-width': 3, 'line-dasharray': [1.5, 1.5] },
    })
    map.addLayer({
      id: 'drag-stop',
      type: 'circle',
      source: 'drag',
      filter: ['==', ['geometry-type'], 'Point'],
      paint: {
        'circle-radius': 11,
        'circle-color': ['get', 'color'],
        'circle-opacity': 0.85,
        'circle-stroke-color': '#ffffff',
        'circle-stroke-width': 3,
      },
    })

    const hint = document.createElement('div')
    hint.className = 'drag-hint'
    hint.hidden = true
    hint.setAttribute('aria-hidden', 'true')
    map.getContainer().append(hint)
    hintElement.current = hint

    const popup = new Popup({ closeButton: false, offset: 12 })
    const describe = (event: MapLayerMouseEvent) => {
      const feature = event.features?.[0]
      if (!feature) {
        return
      }
      const props = feature.properties as Record<string, string>
      const element = document.createElement('div')
      const title = document.createElement('strong')
      title.textContent = props.title
      const body = document.createElement('div')
      body.textContent = props.body
      element.append(title, body)
      if (props.draggable && dragRef.current) {
        const tip = document.createElement('div')
        tip.className = 'map-popup-tip'
        tip.textContent = tr('Arrástrala sobre una ruta para moverla', 'Drag it onto a route to move it')
        element.append(tip)
      }
      popup.setLngLat(event.lngLat).setDOMContent(element).addTo(map)
    }
    const pointer = (event: MapLayerMouseEvent) => {
      if (!session.current) {
        const draggable = Boolean(dragRef.current && event.features?.[0]?.properties?.draggable)
        map.getCanvas().style.cursor = draggable ? 'grab' : 'pointer'
      }
    }
    const leave = () => {
      if (!session.current) {
        map.getCanvas().style.cursor = ''
      }
    }
    const pick = (event: MapLayerMouseEvent) => {
      const vehicleId = event.features?.[0]?.properties?.vehicleId as string | undefined
      if (vehicleId) {
        onSelectRef.current(vehicleId)
      }
    }

    // Dragging: a press on a stop holds the map still; moving past a few pixels picks the stop up
    const paintDrag = () => {
      const current = session.current
      const source = map.getSource('drag') as GeoJSONSource | undefined
      if (!current?.moved) {
        source?.setData(EMPTY)
        return
      }
      const features: Feature[] = [
        {
          type: 'Feature',
          properties: { color: current.target?.color ?? current.color },
          geometry: { type: 'Point', coordinates: current.at },
        },
      ]
      if (current.target) {
        features.unshift({
          type: 'Feature',
          properties: { color: current.target.color },
          geometry: { type: 'LineString', coordinates: [current.target.from, current.at, current.target.to] },
        })
      }
      source?.setData({ type: 'FeatureCollection', features })
    }
    const follow = (point: { x: number; y: number }, at: LngLat) => {
      const current = session.current
      if (!current) {
        return
      }
      if (!current.moved && Math.hypot(point.x - current.origin.x, point.y - current.origin.y) < DRAG_THRESHOLD_PX) {
        return
      }
      if (!current.moved) {
        current.moved = true
        popup.remove()
        map.getCanvas().style.cursor = 'grabbing'
        dragRef.current?.onStart(current.visitId)
      }
      current.pointer = point
      current.at = at
      current.target = dropTarget(point, routesRef.current, detailRef.current, current.visitId, (lngLat) =>
        map.project(lngLat),
      )
      paintDrag()
      showHintRef.current()
    }
    const onMouseMove = (event: MapMouseEvent) => follow(event.point, [event.lngLat.lng, event.lngLat.lat])
    const onTouchMove = (event: MapTouchEvent) => {
      if (session.current) {
        event.preventDefault()
        follow(event.point, [event.lngLat.lng, event.lngLat.lat])
      }
    }
    const finish = (cancelled: boolean) => {
      const current = session.current
      map.off('mousemove', onMouseMove)
      map.off('touchmove', onTouchMove)
      map.off('touchend', onTouchEnd)
      map.off('touchcancel', onTouchCancel)
      window.removeEventListener('mouseup', onMouseUp)
      window.removeEventListener('keydown', onKey)
      session.current = null
      paintDrag()
      showHintRef.current()
      map.getCanvas().style.cursor = ''
      if (current?.moved) {
        dragRef.current?.onEnd(current.visitId, cancelled ? null : current.target)
      }
    }
    const onMouseUp = () => finish(false)
    const onTouchEnd = () => finish(false)
    const onTouchCancel = () => finish(true)
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        finish(true)
      }
    }
    const begin = (event: MapLayerMouseEvent | MapLayerTouchEvent, touch: boolean) => {
      const props = event.features?.[0]?.properties
      if (session.current || !dragRef.current || !props?.draggable || typeof props.visitId !== 'string') {
        return
      }
      if (!touch && (event.originalEvent as MouseEvent).button !== 0) {
        return
      }
      if (touch && (event.originalEvent as TouchEvent).touches.length > 1) {
        return
      }
      // Holds the map still while the stop moves
      event.preventDefault()
      session.current = {
        visitId: props.visitId,
        color: typeof props.color === 'string' ? props.color : '#8c959f',
        origin: event.point,
        moved: false,
        target: null,
        pointer: event.point,
        at: [event.lngLat.lng, event.lngLat.lat],
      }
      if (touch) {
        map.on('touchmove', onTouchMove)
        map.on('touchend', onTouchEnd)
        map.on('touchcancel', onTouchCancel)
      } else {
        map.on('mousemove', onMouseMove)
        window.addEventListener('mouseup', onMouseUp)
      }
      window.addEventListener('keydown', onKey)
    }

    for (const layer of ['stops', 'unassigned']) {
      map.on('click', layer, describe)
      map.on('mouseenter', layer, pointer)
      map.on('mousemove', layer, pointer)
      map.on('mouseleave', layer, leave)
      map.on('mousedown', layer, (event) => begin(event, false))
      map.on('touchstart', layer, (event) => begin(event, true))
    }
    map.on('click', 'routes', pick)
    return () => {
      finish(true)
      popup.remove()
      hint.remove()
      hintElement.current = null
    }
  }, [map])

  // Data, every time the plan, its lines or the selection change
  const draggable = Boolean(drag)
  useEffect(() => {
    if (!map) {
      return
    }
    const opacity = (vehicleId: string) => (selected === null || selected === vehicleId ? 1 : 0.15)
    const lines: Feature[] = routes.map((view) => ({
      type: 'Feature',
      properties: { vehicleId: view.route.vehicleId, color: view.color, opacity: opacity(view.route.vehicleId) },
      geometry: { type: 'LineString', coordinates: lineOf(view, detail, geometry) },
    }))
    const stops: Feature[] = routes.flatMap((view) =>
      view.stops.map(({ stop, visit, sequence }) => ({
        type: 'Feature' as const,
        properties: {
          vehicleId: view.route.vehicleId,
          visitId: visit.id,
          draggable,
          color: view.color,
          sequence,
          late: stop.lateSeconds > 0,
          opacity: opacity(view.route.vehicleId),
          title: `${sequence}. ${visit.customerName}`,
          body: `${view.shift?.vehicleName ?? ''} · ${tr('llega', 'arrives')} ${clock(stop.arrivesAt)}${
            stop.lateSeconds > 0 ? tr(' (tarde)', ' (late)') : ''
          } · ${visit.orderRefs.join(', ')}`,
        },
        geometry: { type: 'Point' as const, coordinates: [visit.longitude, visit.latitude] },
      })),
    )
    const unassignedIds = new Set(detail.solution?.unassignedVisitIds ?? [])
    const unassigned: Feature[] = detail.problem.visits
      .filter((visit) => unassignedIds.has(visit.id) || !detail.solution)
      .map((visit) => ({
        type: 'Feature',
        properties: {
          visitId: visit.id,
          // Before optimizing there are no routes to drop them on
          draggable: draggable && Boolean(detail.solution),
          leftOut: Boolean(detail.solution),
          title: visit.customerName,
          body: detail.solution
            ? `${tr('Fuera del plan', 'Left out of the plan')} · ${visit.orderRefs.join(', ')}`
            : visit.orderRefs.join(', '),
        },
        geometry: { type: 'Point', coordinates: [visit.longitude, visit.latitude] },
      }))
    ;(map.getSource('routes') as GeoJSONSource | undefined)?.setData({ type: 'FeatureCollection', features: lines })
    ;(map.getSource('stops') as GeoJSONSource | undefined)?.setData({ type: 'FeatureCollection', features: stops })
    ;(map.getSource('unassigned') as GeoJSONSource | undefined)?.setData({
      type: 'FeatureCollection',
      features: unassigned,
    })

    depotMarkers.current.forEach((marker) => marker.remove())
    depotMarkers.current = detail.problem.depots.map((depot) => {
      const element = document.createElement('div')
      element.className = 'depot-marker'
      element.title = depot.name
      element.textContent = 'A'
      return new Marker({ element }).setLngLat([depot.longitude, depot.latitude]).addTo(map)
    })

    if (!fitted.current) {
      const bounds = boundsOf(detail)
      if (bounds) {
        map.fitBounds(bounds, { padding: 48, maxZoom: 14, duration: 0 })
        fitted.current = true
      }
    }
  }, [map, detail, routes, geometry, selected, draggable])

  useEffect(
    () => () => {
      depotMarkers.current.forEach((marker) => marker.remove())
    },
    [],
  )

  return <div ref={container} className="map" />
}
