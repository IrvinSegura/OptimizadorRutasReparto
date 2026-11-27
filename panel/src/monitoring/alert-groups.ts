import type { AlertView } from '../api/types'

/**
 * Alerts about the same thing, shown as one line. A late or detoured truck raises a new alert each time the server
 * looks again, so those are grouped by route and kind; every other alert stands alone.
 */
export interface AlertGroup {
  key: string
  /** The one the line shows: the newest still waiting, or the newest of all once none waits. */
  shown: AlertView
  alerts: AlertView[]
  /** Neither seen by the office nor closed by what happened next. */
  pending: AlertView[]
}

/** Still asks for attention: nobody marked it as seen and nothing closed it, such as the stop being delivered. */
export function isPending(alert: AlertView): boolean {
  return !alert.acknowledgedAt && !alert.resolvedAt
}

function keyOf(alert: AlertView): string {
  return alert.kind === 'RUNNING_LATE' || alert.kind === 'OFF_ROUTE' ? `${alert.routeId}:${alert.kind}` : alert.id
}

/** Groups waiting first, then the most recent. */
export function groupAlerts(alerts: AlertView[]): AlertGroup[] {
  const byKey = new Map<string, AlertView[]>()
  for (const alert of alerts) {
    const key = keyOf(alert)
    byKey.set(key, [...(byKey.get(key) ?? []), alert])
  }
  return [...byKey.entries()]
    .map(([key, list]) => {
      const newest = [...list].sort((a, b) => b.createdAt.localeCompare(a.createdAt))
      const pending = newest.filter(isPending)
      return { key, shown: pending[0] ?? newest[0], alerts: newest, pending }
    })
    .sort(
      (a, b) =>
        Number(b.pending.length > 0) - Number(a.pending.length > 0) ||
        b.shown.createdAt.localeCompare(a.shown.createdAt),
    )
}
