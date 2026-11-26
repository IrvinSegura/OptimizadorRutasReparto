// Addresses and their coordinates.

/** The address at a point picked on the map */
export interface PlaceAddress {
  /** Street and number */
  line: string | null
  neighborhood: string | null
  postalCode: string | null
  city: string | null
  state: string | null
  formattedAddress: string
}

export interface GeocodeResult {
  found: boolean
  latitude: number | null
  longitude: number | null
  confidence: number
  formattedAddress: string | null
  precise: boolean
}
