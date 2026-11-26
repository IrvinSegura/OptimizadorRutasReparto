import { useMutation } from '@tanstack/react-query'
import { Crosshair, MapPin, Search } from 'lucide-react'
import { Marker } from 'maplibre-gl'
import { useEffect, useRef, useState } from 'react'
import { geo } from '../api/endpoints'
import type { PlaceAddress } from '../api/types'
import { ButtonSpinner, ErrorMessage } from './ui'
import { useMap } from '../lib/use-map'
import { tr } from '../lib/i18n'

export interface Point {
  latitude: number
  longitude: number
}

/** One line the way people write an address here: street and number, colonia, CP, city and state. */
export function addressText(address: PlaceAddress): string {
  if (!address.line) {
    return address.formattedAddress
  }
  return [address.line, address.neighborhood, address.postalCode && `CP ${address.postalCode}`, address.city, address.state]
    .filter(Boolean)
    .join(', ')
}

/**
 * A place on the map. With `onChange` the person picks it: a click drops the pin, dragging it adjusts it, and
 * "Ubicar" looks up `address`. With `onAddress` too, every pin the person places is turned into its address, for
 * them to correct if the map got the street wrong. Without `onChange`, the map only shows where the place is.
 */
export function LocationPicker({
  value,
  onChange,
  address,
  height = 300,
  onAddress,
}: {
  value: Point | null
  onChange?: (point: Point, formattedAddress?: string) => void
  address?: string
  height?: number
  onAddress?: (address: PlaceAddress) => void
}) {
  const container = useRef<HTMLDivElement>(null)
  const map = useMap(container, value ? [value.longitude, value.latitude] : undefined, value ? 15 : 10)
  const marker = useRef<Marker | null>(null)
  // The map's listeners outlive renders; they read the latest callback from here
  const change = useRef(onChange)
  change.current = onChange
  const editable = Boolean(onChange)
  const addressFound = useRef(onAddress)
  addressFound.current = onAddress
  // Only the answer for the latest pin counts: an earlier, slower one must not overwrite it
  const lookup = useRef(0)
  const [reading, setReading] = useState<'idle' | 'reading' | 'none' | 'failed'>('idle')

  // The person placed the pin: tell the form, then look up what is there
  const picked = useRef((point: Point) => {
    change.current?.(point)
    if (!addressFound.current) {
      return
    }
    const ticket = ++lookup.current
    setReading('reading')
    geo
      .reverse(point)
      .then((found) => {
        if (ticket !== lookup.current) {
          return
        }
        setReading(found ? 'idle' : 'none')
        if (found) {
          addressFound.current?.(found)
        }
      })
      .catch(() => ticket === lookup.current && setReading('failed'))
  })

  const search = useMutation({
    mutationFn: () => geo.geocode(address ?? ''),
    onSuccess: (result) => {
      if (result.found && result.latitude !== null && result.longitude !== null) {
        change.current?.({ latitude: result.latitude, longitude: result.longitude }, result.formattedAddress ?? undefined)
        map?.flyTo({ center: [result.longitude, result.latitude], zoom: 16 })
      }
    },
  })

  // A map created while its dialog was opening measures zero; measure it again once it shows
  useEffect(() => {
    map?.resize()
  }, [map])

  useEffect(() => {
    if (!map || !editable) {
      return
    }
    const onClick = (event: { lngLat: { lat: number; lng: number } }) =>
      picked.current({ latitude: event.lngLat.lat, longitude: event.lngLat.lng })
    map.getCanvas().style.cursor = 'crosshair'
    map.on('click', onClick)
    return () => {
      map.off('click', onClick)
    }
  }, [map, editable])

  useEffect(() => {
    if (!map) {
      return
    }
    if (!value) {
      marker.current?.remove()
      marker.current = null
      return
    }
    if (!marker.current) {
      const pin = new Marker({ color: '#d1242f', draggable: editable }).setLngLat([value.longitude, value.latitude])
      pin.on('dragend', () => {
        const at = pin.getLngLat()
        picked.current({ latitude: at.lat, longitude: at.lng })
      })
      marker.current = pin.addTo(map)
    } else {
      marker.current.setLngLat([value.longitude, value.latitude])
    }
  }, [map, value, editable])

  const notFound = search.data && !search.data.found
  return (
    <div className="location-picker">
      {editable && (
        <div className="location-picker-bar">
          <p className="muted row">
            <MapPin size={14} />
            {tr('Haz clic en el mapa donde está y arrastra el pin para afinarlo.', 'Click the map where it is and drag the pin to fine-tune it.')}
          </p>
          <button
            type="button"
            className="secondary sm"
            disabled={!address?.trim() || search.isPending}
            onClick={() => search.mutate()}
            title={tr('Buscar la dirección escrita en el mapa', 'Find the typed address on the map')}
          >
            {search.isPending ? <ButtonSpinner /> : <Search />}
            {tr('Ubicar dirección', 'Locate address')}
          </button>
        </div>
      )}
      <div ref={container} className="location-picker-map" style={{ height }} />
      <div className="location-picker-foot">
        {value ? (
          <span className="mono muted row">
            <Crosshair size={14} />
            {value.latitude.toFixed(6)}, {value.longitude.toFixed(6)}
          </span>
        ) : (
          <span className="muted">
            {editable
              ? tr('Sin punto: marca el lugar en el mapa.', 'No point: mark the place on the map.')
              : tr('Sin punto en el mapa.', 'No point on the map.')}
          </span>
        )}
        {notFound && (
          <span className="text-warning">
            {tr('No encontramos esa dirección; márcala en el mapa.', 'We could not find that address; mark it on the map.')}
          </span>
        )}
        {reading === 'reading' && (
          <span className="muted">{tr('Buscando la dirección de ese punto…', 'Looking up the address of that point…')}</span>
        )}
        {reading === 'none' && (
          <span className="text-warning">
            {tr('El mapa no tiene una dirección ahí; escríbela.', 'The map has no address there; type it.')}
          </span>
        )}
        {reading === 'failed' && (
          <span className="text-warning">{tr('No se pudo leer la dirección; escríbela.', 'Could not read the address; type it.')}</span>
        )}
      </div>
      <ErrorMessage error={search.error} />
    </div>
  )
}
