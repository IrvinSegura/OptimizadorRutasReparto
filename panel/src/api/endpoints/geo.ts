import { api } from '../http'
import type {
  GeocodeResult,
  PlaceAddress,
} from '../types'

export const geo = {
  geocode: (line: string) => api<GeocodeResult>('/api/v1/geo/geocode', { json: { line } }),
  // 204 when the provider knows no address there
  reverse: (point: { latitude: number; longitude: number }) =>
    api<PlaceAddress | undefined>('/api/v1/geo/reverse', { json: point }).then((address) => address ?? null),
}
