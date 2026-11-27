import { useQueryClient } from '@tanstack/react-query'
import { useCallback, useEffect, useRef, useState } from 'react'
import { followEvents } from '../api/sse'
import type { PlanProgress, ScenarioSummary } from '../api/types'

/**
 * Follows the scenario's event stream while the page is open: 'status' on connect, then 'progress' each time the
 * optimizer finds a better plan. The plan itself is re-read at most every two seconds so the map moves with it.
 */
export function useLiveProgress(id: string): [PlanProgress | null, () => void] {
  const queryClient = useQueryClient()
  const [progress, setProgress] = useState<PlanProgress | null>(null)
  const lastRead = useRef(0)
  const pending = useRef<ReturnType<typeof setTimeout> | null>(null)

  useEffect(() => {
    setProgress(null)
    const controller = new AbortController()
    const reread = () => {
      lastRead.current = Date.now()
      pending.current = null
      void queryClient.invalidateQueries({ queryKey: ['plan', id] })
    }
    void followEvents(
      `/api/v1/plans/${id}/events`,
      (event) => {
        if (event.event === 'status') {
          const summary = JSON.parse(event.data) as ScenarioSummary
          setProgress({
            organizationId: '',
            scenarioId: summary.id,
            status: summary.status,
            score: summary.score,
            feasible: summary.feasible,
            finished: summary.finished,
            kpis: summary.kpis,
            error: null,
          })
        } else if (event.event === 'progress') {
          const next = JSON.parse(event.data) as PlanProgress
          setProgress(next)
          if (next.status !== 'SOLVING') {
            reread()
            void queryClient.invalidateQueries({ queryKey: ['plans'] })
          } else if (!pending.current) {
            pending.current = setTimeout(reread, Math.max(0, 2_000 - (Date.now() - lastRead.current)))
          }
        }
      },
      controller.signal,
    )
    return () => {
      controller.abort()
      if (pending.current) {
        clearTimeout(pending.current)
        pending.current = null
      }
    }
  }, [id, queryClient])

  const clear = useCallback(() => setProgress(null), [])
  return [progress, clear]
}
