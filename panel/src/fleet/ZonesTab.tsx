import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Clock, Eraser, MapPinned, Pencil, Plus, ShieldBan, Undo2 } from 'lucide-react'
import type { GeoJSONSource, Map as MapLibreMap } from 'maplibre-gl'
import { useEffect, useRef, useState, type FormEvent } from 'react'
import { fleet, type ZoneRequest } from '../api/endpoints'
import { useSession } from '../api/session'
import type { VehicleType, ZoneView } from '../api/types'
import { ArchiveButton } from '../components/ArchiveButton'
import { TimeInput } from '../components/pickers'
import { useToast } from '../components/toast'
import { ButtonSpinner, EmptyState, ErrorMessage, Field, Modal, Skeleton } from '../components/ui'
import { useMap } from '../lib/use-map'
import { shortTime } from '../lib/format'
import { canAdminister, VEHICLE_TYPES } from '../lib/labels'
import './zones.css'
import { tr } from '../lib/i18n'

export type Corner = { latitude: number; longitude: number }

/** Anything with a polygon to show on a map; without a color it takes the restricted zones' red. */
export type DrawnZone = { id: string; name: string; area: Corner[]; color?: string }

const ZONE_COLOR = '#d1242f'

/** When a zone holds, in words: the whole day, or between two hours (past midnight when it ends earlier). */
export function zoneHours(zone: Pick<ZoneView, 'restrictedFrom' | 'restrictedTo'>): string {
  if (!zone.restrictedFrom || !zone.restrictedTo) {
    return tr('Todo el día', 'All day')
  }
  const from = shortTime(zone.restrictedFrom)
  const to = shortTime(zone.restrictedTo)
  return zone.restrictedFrom > zone.restrictedTo
    ? tr(`${from}–${to} (cruza la medianoche)`, `${from}–${to} (crosses midnight)`)
    : `${from}–${to}`
}

function ring(area: Corner[]): [number, number][] {
  const points = area.map((corner) => [corner.longitude, corner.latitude] as [number, number])
  return points.length > 0 ? [...points, points[0]] : points
}

function zonesGeoJson(zones: DrawnZone[]): GeoJSON.FeatureCollection {
  return {
    type: 'FeatureCollection',
    features: zones
      .filter((zone) => zone.area.length >= 3)
      .map((zone) => ({
        type: 'Feature',
        id: zone.id,
        properties: { id: zone.id, name: zone.name, color: zone.color ?? ZONE_COLOR },
        geometry: { type: 'Polygon', coordinates: [ring(zone.area)] },
      })),
  }
}

/** Fits the map to every corner given; nothing to fit leaves it where it is. */
function fitTo(map: MapLibreMap, corners: Corner[]) {
  if (corners.length === 0) {
    return
  }
  const lngs = corners.map((corner) => corner.longitude)
  const lats = corners.map((corner) => corner.latitude)
  map.fitBounds(
    [
      [Math.min(...lngs), Math.min(...lats)],
      [Math.max(...lngs), Math.max(...lats)],
    ],
    { padding: 48, maxZoom: 15, duration: 0 },
  )
}

function useZones() {
  return useQuery({ queryKey: ['zones'], queryFn: fleet.zones, staleTime: 60_000 })
}

export function Zones() {
  const session = useSession()
  const zones = useZones()
  const admin = canAdminister(session.role)
  const [editing, setEditing] = useState<ZoneView | 'new' | null>(null)
  const [highlighted, setHighlighted] = useState<string | null>(null)

  return (
    <>
      <div className="zones-intro">
        <div>
          <h2>{tr('Zonas restringidas', 'Restricted zones')}</h2>
          <p className="muted">
            {tr(
              'Áreas donde algunos tipos de vehículo no pueden entrar, todo el día o en un horario. El optimizador no manda ahí a esos vehículos; los planes ya publicados no cambian.',
              'Areas some vehicle types cannot enter, all day or at certain hours. The optimizer does not send those vehicles there; plans already published do not change.',
            )}
          </p>
        </div>
        {admin && (
          <button type="button" onClick={() => setEditing('new')}>
            <Plus />
            {tr('Dibujar zona', 'Draw zone')}
          </button>
        )}
      </div>
      {zones.isLoading ? (
        <div className="zones-loading">
          <Skeleton height={120} />
          <Skeleton height={120} />
        </div>
      ) : zones.error ? (
        <ErrorMessage error={zones.error} />
      ) : (zones.data ?? []).length === 0 ? (
        <EmptyState
          icon={ShieldBan}
          title={tr('Sin zonas restringidas', 'No restricted zones')}
          action={
            admin ? (
              <button type="button" onClick={() => setEditing('new')}>
                <Plus />
                {tr('Dibujar la primera', 'Draw the first one')}
              </button>
            ) : undefined
          }
        >
          {tr(
            'Dibuja el centro, un fraccionamiento o cualquier área donde los camiones grandes no pueden pasar.',
            'Draw downtown, a gated community or any area big trucks cannot go through.',
          )}
        </EmptyState>
      ) : (
        <div className="zones-layout">
          <ul className="zone-list">
            {zones.data!.map((zone) => (
              <li
                key={zone.id}
                className={highlighted === zone.id ? 'active' : undefined}
                onMouseEnter={() => setHighlighted(zone.id)}
                onMouseLeave={() => setHighlighted(null)}
              >
                <div className="zone-card-head">
                  <span className="zone-swatch" aria-hidden />
                  <strong>{zone.name}</strong>
                  {admin && (
                    <button
                      type="button"
                      className="icon-button"
                      title={tr(`Editar ${zone.name}`, `Edit ${zone.name}`)}
                      aria-label={tr(`Editar ${zone.name}`, `Edit ${zone.name}`)}
                      onClick={() => setEditing(zone)}
                    >
                      <Pencil />
                    </button>
                  )}
                </div>
                <div className="zone-types">
                  {zone.blockedTypes.map((type) => (
                    <span key={type} className="zone-type">
                      {VEHICLE_TYPES[type]}
                    </span>
                  ))}
                </div>
                <span className="zone-hours muted">
                  <Clock size={13} />
                  {zoneHours(zone)}
                </span>
              </li>
            ))}
          </ul>
          <ZonesOverview zones={zones.data!} highlighted={highlighted} onPick={admin ? setEditing : undefined} />
        </div>
      )}
      {editing && <ZoneDialog zone={editing === 'new' ? undefined : editing} onClose={() => setEditing(null)} />}
    </>
  )
}

/** Every zone on one map, each in its color; with `onPick`, clicking one opens it. */
export function ZonesOverview<T extends DrawnZone>({
  zones,
  highlighted,
  onPick,
  dashed = true,
}: {
  zones: T[]
  highlighted: string | null
  onPick?: (zone: T) => void
  dashed?: boolean
}) {
  const container = useRef<HTMLDivElement>(null)
  const map = useMap(container)
  const pick = useRef(onPick)
  pick.current = onPick
  const latest = useRef(zones)
  latest.current = zones
  const fitted = useRef(false)

  useEffect(() => {
    if (!map) {
      return
    }
    map.addSource('zones', { type: 'geojson', data: zonesGeoJson([]) })
    map.addLayer({
      id: 'zones-fill',
      type: 'fill',
      source: 'zones',
      paint: {
        'fill-color': ['get', 'color'],
        'fill-opacity': ['case', ['boolean', ['feature-state', 'highlighted'], false], 0.32, 0.16],
      },
    })
    map.addLayer({
      id: 'zones-line',
      type: 'line',
      source: 'zones',
      paint: dashed
        ? { 'line-color': ['get', 'color'], 'line-width': 2, 'line-dasharray': [2, 1] }
        : { 'line-color': ['get', 'color'], 'line-width': 2 },
    })
    map.addLayer({
      id: 'zones-label',
      type: 'symbol',
      source: 'zones',
      layout: { 'text-field': ['get', 'name'], 'text-size': 12, 'text-font': ['Noto Sans Bold'] },
      paint: { 'text-color': '#1f2328', 'text-halo-color': '#ffffff', 'text-halo-width': 1.5 },
    })
    const click = (event: { features?: { properties: { id?: string } }[] }) => {
      const id = event.features?.[0]?.properties.id
      const zone = latest.current.find((item) => item.id === id)
      if (zone) {
        pick.current?.(zone)
      }
    }
    const enter = () => {
      if (pick.current) map.getCanvas().style.cursor = 'pointer'
    }
    const leave = () => {
      map.getCanvas().style.cursor = ''
    }
    map.on('click', 'zones-fill', click)
    map.on('mouseenter', 'zones-fill', enter)
    map.on('mouseleave', 'zones-fill', leave)
    return () => {
      map.off('click', 'zones-fill', click)
      map.off('mouseenter', 'zones-fill', enter)
      map.off('mouseleave', 'zones-fill', leave)
    }
  }, [map, dashed])

  useEffect(() => {
    const source = map?.getSource('zones') as GeoJSONSource | undefined
    if (!map || !source) {
      return
    }
    source.setData(zonesGeoJson(zones))
    if (!fitted.current) {
      fitTo(map, zones.flatMap((zone) => zone.area))
      fitted.current = true
    }
  }, [map, zones])

  useEffect(() => {
    if (!map || !map.getSource('zones')) {
      return
    }
    zones.forEach((zone) => map.setFeatureState({ source: 'zones', id: zone.id }, { highlighted: zone.id === highlighted }))
  }, [map, zones, highlighted])

  return <div ref={container} className="zones-map" />
}

const ALL_TYPES = Object.keys(VEHICLE_TYPES) as VehicleType[]

function ZoneDialog({ zone, onClose }: { zone?: ZoneView; onClose: () => void }) {
  const toast = useToast()
  const queryClient = useQueryClient()
  const [name, setName] = useState(zone?.name ?? '')
  const [area, setArea] = useState<Corner[]>(zone?.area ?? [])
  const [types, setTypes] = useState<VehicleType[]>(zone?.blockedTypes ?? ['TRUCK_10T'])
  const [allDay, setAllDay] = useState(!zone?.restrictedFrom)
  const [from, setFrom] = useState(shortTime(zone?.restrictedFrom) || '07:00')
  const [to, setTo] = useState(shortTime(zone?.restrictedTo) || '21:00')

  const refresh = () => void queryClient.invalidateQueries({ queryKey: ['zones'] })
  const save = useMutation({
    mutationFn: () => {
      const body: ZoneRequest = {
        name: name.trim(),
        area,
        blockedTypes: types,
        restrictedFrom: allDay ? null : from,
        restrictedTo: allDay ? null : to,
      }
      return zone ? fleet.updateZone(zone.id, body) : fleet.createZone(body)
    },
    onSuccess: () => {
      refresh()
      toast.success(zone ? tr('Zona guardada', 'Zone saved') : tr('Zona creada', 'Zone created'))
      onClose()
    },
  })

  const sameHours = !allDay && from === to
  const problem =
    area.length < 3
      ? tr('Marca al menos tres esquinas en el mapa.', 'Mark at least three corners on the map.')
      : types.length === 0
        ? tr('Elige al menos un tipo de vehículo.', 'Choose at least one vehicle type.')
        : !allDay && (!from || !to)
          ? tr('Escribe las dos horas o marca «Todo el día».', 'Enter both times or tick “All day”.')
          : sameHours
            ? tr('La restricción debe empezar y terminar a distinta hora.', 'The restriction must start and end at different times.')
            : null

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (!problem) {
      save.mutate()
    }
  }

  return (
    <Modal
      title={zone ? tr('Editar zona restringida', 'Edit restricted zone') : tr('Nueva zona restringida', 'New restricted zone')}
      description={tr(
        'Haz clic en el mapa para marcar las esquinas en orden; la zona se cierra sola.',
        'Click on the map to mark the corners in order; the zone closes by itself.',
      )}
      icon={MapPinned}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={submit}>
        <Field
          label={tr('Nombre', 'Name')}
          hint={tr('Como la conoce el equipo, p. ej. «Centro» o «Barrio Antiguo».', 'As the team knows it, e.g. “Downtown” or “Old Town”.')}
        >
          <input required maxLength={80} value={name} onChange={(event) => setName(event.target.value)} />
        </Field>
        <div className="field zone-schedule">
          <span className="field-label">{tr('Horario de la restricción', 'Restriction hours')}</span>
          <label className="check">
            <input type="checkbox" checked={allDay} onChange={(event) => setAllDay(event.target.checked)} />
            {tr('Todo el día', 'All day')}
          </label>
          {!allDay && (
            <div className="zone-hours-inputs">
              <TimeInput value={from} onChange={setFrom} placeholder={tr('Desde', 'From')} />
              <span className="muted">{tr('a', 'to')}</span>
              <TimeInput value={to} onChange={setTo} placeholder={tr('Hasta', 'Until')} />
            </div>
          )}
          <span className="field-hint">
            {allDay
              ? tr('No pueden entrar a ninguna hora.', 'They cannot enter at any time.')
              : from > to && to
                ? tr('Cruza la medianoche.', 'Crosses midnight.')
                : tr('Fuera de ese horario sí pueden.', 'Outside those hours they can.')}
          </span>
        </div>
        <fieldset className="span-all checks">
          <legend>{tr('No pueden entrar', 'Cannot enter')}</legend>
          {ALL_TYPES.map((type) => (
            <label key={type} className="check">
              <input
                type="checkbox"
                checked={types.includes(type)}
                onChange={(event) =>
                  setTypes(event.target.checked ? [...types, type] : types.filter((item) => item !== type))
                }
              />
              {VEHICLE_TYPES[type]}
            </label>
          ))}
        </fieldset>
        <div className="span-all">
          <ZoneDrawer area={area} onChange={setArea} />
        </div>
        <div className="span-all">
          {problem && (area.length > 0 || types.length === 0) && <p className="text-warning zone-problem">{problem}</p>}
          <ErrorMessage error={save.error} />
        </div>
        <div className="actions span-all">
          {zone && (
            <ArchiveButton
              what={tr('zona', 'zone')}
              doneTitle={tr('Zona archivada', 'Zone archived')}
              run={() => fleet.archiveZone(zone.id)}
              onDone={() => {
                refresh()
                onClose()
              }}
            />
          )}
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={save.isPending || !name.trim() || !!problem}>
            {save.isPending && <ButtonSpinner />}
            {tr('Guardar zona', 'Save zone')}
          </button>
        </div>
      </form>
    </Modal>
  )
}

/** A map to draw a polygon on: each click adds a corner, in order. */
export function ZoneDrawer({
  area,
  onChange,
  color = ZONE_COLOR,
}: {
  area: Corner[]
  onChange: (area: Corner[]) => void
  color?: string
}) {
  const container = useRef<HTMLDivElement>(null)
  const map = useMap(container)
  const latest = useRef(area)
  latest.current = area
  const change = useRef(onChange)
  change.current = onChange

  useEffect(() => {
    if (!map) {
      return
    }
    map.resize()
    fitTo(map, latest.current)
    map.addSource('draft', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } })
    map.addLayer({
      id: 'draft-fill',
      type: 'fill',
      source: 'draft',
      filter: ['==', ['geometry-type'], 'Polygon'],
      paint: { 'fill-color': color, 'fill-opacity': 0.18 },
    })
    map.addLayer({
      id: 'draft-line',
      type: 'line',
      source: 'draft',
      filter: ['!=', ['geometry-type'], 'Point'],
      paint: { 'line-color': color, 'line-width': 2 },
    })
    map.addLayer({
      id: 'draft-corners',
      type: 'circle',
      source: 'draft',
      filter: ['==', ['geometry-type'], 'Point'],
      paint: {
        'circle-radius': 5,
        'circle-color': '#ffffff',
        'circle-stroke-color': color,
        'circle-stroke-width': 2,
      },
    })
    map.getCanvas().style.cursor = 'crosshair'
    const click = (event: { lngLat: { lat: number; lng: number } }) =>
      change.current([...latest.current, { latitude: event.lngLat.lat, longitude: event.lngLat.lng }])
    map.on('click', click)
    return () => {
      map.off('click', click)
    }
    // Set up once per map; the effect below follows color changes
  }, [map])

  useEffect(() => {
    if (!map || !map.getLayer('draft-fill')) {
      return
    }
    map.setPaintProperty('draft-fill', 'fill-color', color)
    map.setPaintProperty('draft-line', 'line-color', color)
    map.setPaintProperty('draft-corners', 'circle-stroke-color', color)
  }, [map, color])

  useEffect(() => {
    const source = map?.getSource('draft') as GeoJSONSource | undefined
    if (!source) {
      return
    }
    const coordinates = area.map((corner) => [corner.longitude, corner.latitude])
    const shape: GeoJSON.Feature[] =
      area.length >= 3
        ? [{ type: 'Feature', properties: {}, geometry: { type: 'Polygon', coordinates: [ring(area)] } }]
        : area.length === 2
          ? [{ type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates } }]
          : []
    source.setData({
      type: 'FeatureCollection',
      features: [
        ...shape,
        ...coordinates.map(
          (point): GeoJSON.Feature => ({ type: 'Feature', properties: {}, geometry: { type: 'Point', coordinates: point } }),
        ),
      ],
    })
  }, [map, area])

  return (
    <div className="zone-drawer">
      <div className="zone-drawer-bar">
        <span className="muted">
          {area.length === 0
            ? tr('Haz clic en el mapa para marcar la primera esquina.', 'Click on the map to mark the first corner.')
            : tr(
                `${area.length} ${area.length === 1 ? 'esquina' : 'esquinas'}${area.length < 3 ? ' — faltan ' + (3 - area.length) : ''}`,
                `${area.length} ${area.length === 1 ? 'corner' : 'corners'}${area.length < 3 ? ' — ' + (3 - area.length) + ' to go' : ''}`,
              )}
        </span>
        <div className="row">
          <button type="button" className="secondary sm" disabled={area.length === 0} onClick={() => onChange(area.slice(0, -1))}>
            <Undo2 />
            {tr('Deshacer', 'Undo')}
          </button>
          <button type="button" className="secondary sm" disabled={area.length === 0} onClick={() => onChange([])}>
            <Eraser />
            {tr('Borrar', 'Clear')}
          </button>
        </div>
      </div>
      <div ref={container} className="zone-drawer-map" />
    </div>
  )
}
