// Shapes several API modules share: pages of results, days of the week, import reports.
// Dates are ISO strings, times "HH:mm[:ss]" and money whole cents.

import type { Dimension } from '@shared'

export type CapacityDimension = Dimension

export interface PageResult<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export type DayOfWeek = 'MONDAY' | 'TUESDAY' | 'WEDNESDAY' | 'THURSDAY' | 'FRIDAY' | 'SATURDAY' | 'SUNDAY'

export type VehicleSkill = 'REFRIGERATED' | 'LIFTGATE' | 'SMALL_ACCESS'

export interface ImportReport {
  dryRun: boolean
  applied: boolean
  totalRows: number
  created: number
  updated: number
  /** Rows with errors, left out of what was or would be saved. */
  skipped: number
  errors: { line: number; column: string | null; message: string }[]
}
