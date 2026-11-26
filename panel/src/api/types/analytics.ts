// Results of a period (from one day to another, both included) and what the data suggests changing.

/** Rates go from 0 to 1 and are null when there is nothing to divide by; minutes are averages, late is positive. */
export interface AnalyticsKpis {
  stops: number
  visited: number
  delivered: number
  failed: number
  pending: number
  /** Delivered within their hours over delivered */
  onTimeRate: number | null
  /** On time and complete over visited */
  otifRate: number | null
  failureRate: number | null
  averageDelayMinutes: number | null
  routes: number
  routesCompleted: number
  vehicles: number
  plannedKm: number
  /** Planned km of the routes whose driven km are known */
  plannedKmMeasured: number
  drivenKm: number
  measuredRoutes: number
  /** Driven over planned on the same routes, minus one */
  kmDeviation: number | null
  costCents: number
  costPerDeliveryCents: number | null
  utilization: number | null
  ratingAverage: number | null
  ratings: number
  eta: EtaAccuracy
  /** Finished routes whose vehicle's emissions are known; null when none is */
  co2Kg: number | null
  co2Routes: number
}

/** The first estimate each stop got once its route started (what the customer was told) against the real arrival. */
export interface EtaAccuracy {
  /** Stops with both */
  measured: number
  /** Arrived within accurateMinutes of it, either way, over measured */
  accurateRate: number | null
  /** How far from it, either way */
  averageErrorMinutes: number | null
  /** Arrival minus estimate: positive means trucks arrive later than told */
  averageBiasMinutes: number | null
  accurateMinutes: number
}

export interface AnalyticsDay {
  date: string
  routes: number
  visited: number
  delivered: number
  failed: number
  onTimeRate: number | null
  otifRate: number | null
  etaAccurateRate: number | null
}

export interface AnalyticsSummary {
  from: string
  to: string
  currency: string
  kpis: AnalyticsKpis
  days: AnalyticsDay[]
  failureReasons: { reason: string; count: number }[]
}

export interface DriverResult {
  driverId: string
  driverName: string
  routes: number
  visited: number
  delivered: number
  failed: number
  onTimeRate: number | null
  otifRate: number | null
  failureRate: number | null
  averageDelayMinutes: number | null
  plannedKm: number
  drivenKm: number
  kmDeviation: number | null
  costPerDeliveryCents: number | null
  utilization: number | null
  ratingAverage: number | null
  ratings: number
  eta: EtaAccuracy
}

export interface CustomerResult {
  locationId: string
  customerCode: string | null
  customerName: string
  visited: number
  delivered: number
  failed: number
  late: number
  onTimeRate: number | null
  failureRate: number | null
  averageDelayMinutes: number | null
  averageServiceMinutes: number | null
  plannedServiceMinutes: number
  topFailureReason: string | null
  lastVisit: string | null
}

export type HeatKind = 'DELIVERIES' | 'FAILURES' | 'LATE'

export interface Heatmap {
  kind: HeatKind
  cells: { latitude: number; longitude: number; count: number }[]
  max: number
  total: number
}

/** What the last deliveries at a place show against the service time plans use */
export interface ServiceTimeSuggestion {
  locationId: string
  customerId: string
  customerCode: string | null
  customerName: string
  label: string
  currentMinutes: number
  /** The median of the recent visits, in whole minutes */
  suggestedMinutes: number
  visits: number
  /** A quarter of the visits take less than this, a quarter more than highMinutes */
  lowMinutes: number
  highMinutes: number
  lastVisit: string | null
}

/** Where deliveries really happen at a place, learned from the phone's position at each proof. */
export interface LocationSuggestion {
  locationId: string
  customerId: string
  customerCode: string | null
  customerName: string
  label: string
  address: string
  currentLatitude: number
  currentLongitude: number
  suggestedLatitude: number
  suggestedLongitude: number
  /** How far the point would move */
  distanceMeters: number
  /** The recent proofs it is learned from, and how many were recorded near the suggested point */
  proofs: number
  agreeing: number
  lastVisit: string | null
}

/** Hours are local; a band runs from fromHour to toHour, exclusive. */
export interface TrafficBand {
  dayKind: 'WEEKDAY' | 'SATURDAY' | 'SUNDAY'
  fromHour: number
  toHour: number
  /** Real driving time over the routing engine's: 1.3 is 30 % longer */
  factor: number
  /** Legs it was learned from; 0 when the band had too few and uses its whole day's factor */
  samples: number
}

/** Errors are average minutes, either way, on the days after the factors were learned. */
export interface TrafficBacktest {
  trainedFrom: string
  trainedTo: string
  testedFrom: string
  testedTo: string
  routes: number
  legs: number
  legErrorBeforeMinutes: number
  legErrorAfterMinutes: number
  stops: number
  etaErrorBeforeMinutes: number
  etaErrorAfterMinutes: number
  /** How much smaller the arrival error gets: 0.2 is 20 % */
  improvement: number | null
}

export interface TrafficSuggestion {
  enabled: boolean
  learnedAt: string | null
  changedAt: string | null
  /** Legs kept in the last 8 weeks */
  legs: number
  minSamples: number
  factors: TrafficBand[]
  backtest: TrafficBacktest | null
}

/** A place expected to order on a day, from its recent orders. */
export interface DemandSuggestion {
  locationId: string
  customerId: string
  customerCode: string | null
  customerName: string
  label: string
  date: string
  /** WEEKDAY: its habit on this weekday; INTERMITTENT: it orders every so many days */
  method: 'WEEKDAY' | 'INTERMITTENT'
  confidence: 'HIGH' | 'MEDIUM' | 'LOW'
  /** Per capacity dimension, in base units */
  quantities: number[]
  /** For WEEKDAY: 1 weekly, 2 every other week */
  cadenceWeeks: number
  weeksSeen: number
  weeksOrdered: number
  /** For INTERMITTENT, the usual days between orders */
  intervalDays: number
  lastOrder: string | null
  daysSinceLast: number
}

/** How the forecast did over the last four weeks. Shares are 0 to 1; null without data. */
export interface DemandAccuracy {
  from: string
  to: string
  dimension: string
  suggested: number
  ordered: number
  hits: number
  precision: number | null
  recall: number | null
  wape: number | null
  /** The error of repeating what each place ordered a week before */
  naiveWape: number | null
}

export interface DemandSuggestions {
  date: string
  dimensions: string[]
  units: string[]
  suggestions: DemandSuggestion[]
  accuracy: DemandAccuracy
}
