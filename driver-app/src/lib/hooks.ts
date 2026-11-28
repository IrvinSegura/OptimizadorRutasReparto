import { liveQuery } from 'dexie'
import { useCallback, useEffect, useRef, useState, useSyncExternalStore } from 'react'
import { onTrackingHealth, trackingHealth } from '../device/gps'
import { onSyncState, syncState } from '../offline/sync'

/**
 * The result of a query on the phone's database, kept current as the data changes.
 */
export function useLive<T>(query: () => Promise<T>, deps: unknown[] = []): T | undefined {
  const [value, setValue] = useState<T>()
  useEffect(() => {
    const subscription = liveQuery(query).subscribe({ next: setValue, error: console.error })
    return () => subscription.unsubscribe()
  }, deps)
  return value
}

export function useSyncState() {
  return useSyncExternalStore(onSyncState, syncState)
}

export function useTrackingHealth() {
  return useSyncExternalStore(onTrackingHealth, trackingHealth)
}

/**
 * Runs a submit once at a time: a second tap while the first waits for the GPS (up to several seconds) is ignored,
 * so it never queues the same delivery, incident or vehicle check twice. {@code busy} disables the button meanwhile.
 */
export function useGuarded() {
  const running = useRef(false)
  const [busy, setBusy] = useState(false)
  const guarded = useCallback(
    <A extends unknown[]>(work: (...args: A) => Promise<void>) =>
      async (...args: A): Promise<void> => {
        if (running.current) {
          ;(args[0] as { preventDefault?: () => void } | undefined)?.preventDefault?.()
          return
        }
        running.current = true
        setBusy(true)
        try {
          await work(...args)
        } finally {
          running.current = false
          setBusy(false)
        }
      },
    [],
  )
  return { busy, guarded }
}
