// Archived catalogs.

export interface ArchivedFleetItem {
  catalog: 'DEPOT' | 'VEHICLE' | 'DRIVER'
  id: string
  name: string
  /** The plate of a vehicle, the phone of a driver */
  detail: string | null
  archivedAt: string
  /** Why it cannot come back yet */
  blocker: 'DEPOT_ARCHIVED' | 'PLATE_TAKEN' | null
}

export interface ArchivedCustomer {
  id: string
  code: string
  name: string
  archivedAt: string
  /** An active customer has its code now */
  codeTaken: boolean
}
