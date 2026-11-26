// Customers, their places and the review queue of imports.

import type { TimeWindow } from '@shared'
import type { DayOfWeek, VehicleSkill } from './common'
import type { NoticeLanguage } from './notifications'

export interface LocationView {
  id: string
  customerId: string
  label: string | null
  addressLine: string
  neighborhood: string | null
  postalCode: string | null
  city: string | null
  state: string | null
  formattedAddress: string | null
  latitude: number | null
  longitude: number | null
  geocodeStatus: string
  geocodeConfidence: number | null
  serviceMinutes: number
  accessNotes: string | null
  requiredSkills: VehicleSkill[]
  windows: Partial<Record<DayOfWeek, TimeWindow[]>>
  /** The driver the place would rather see; null for anyone */
  preferredDriverId: string | null
  /** The hours it would rather receive, inside its windows; null for any time */
  preferredWindow: TimeWindow | null
}

/** A customer with every place it receives at. */
export interface CustomerView {
  id: string
  code: string
  name: string
  contactName: string | null
  phone: string | null
  email: string | null
  /** What the customer reads notices in */
  language: NoticeLanguage
  locations: LocationView[]
}

export interface CustomerSummary {
  id: string
  code: string
  name: string
  phone: string | null
  mainLocation: LocationView | null
}

/** Locations waiting for a person to check them on the map: the first ones, and how many there are in all. */
export interface ReviewQueue {
  total: number
  items: ReviewItem[]
}

export interface ReviewItem {
  customerCode: string
  customerName: string
  location: LocationView
}
