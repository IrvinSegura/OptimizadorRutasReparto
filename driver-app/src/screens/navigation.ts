import { useCallback, useEffect, useState } from 'react'

export type Place =
  | { name: 'route' }
  | { name: 'stop'; stopId: string }
  | { name: 'deliver'; stopId: string }
  | { name: 'fail'; stopId: string }
  | { name: 'incident'; stopId: string | null }
  | { name: 'finish' }
  | { name: 'map' }
  | { name: 'load' }
  | { name: 'history' }
  | { name: 'incidents'; incidentId: string | null }
  | { name: 'chat' }

export type Go = (place: Place) => void

// The back button of the phone walks back through the screens instead of leaving the app
export function usePlace(): [Place, (place: Place) => void] {
  const [place, setPlace] = useState<Place>(() => (window.history.state as Place | null) ?? openedFrom() ?? { name: 'route' })
  useEffect(() => {
    const onPop = (event: PopStateEvent) => setPlace((event.state as Place | null) ?? { name: 'route' })
    window.addEventListener('popstate', onPop)
    return () => window.removeEventListener('popstate', onPop)
  }, [])
  const go = useCallback((next: Place) => {
    if (next.name === 'route') {
      window.history.replaceState(next, '')
    } else {
      window.history.pushState(next, '')
    }
    setPlace(next)
    // A new screen starts at its top, not where the last one was scrolled to
    window.scrollTo({ top: 0 })
  }, [])
  // Tapping the office's answer while the app is open goes straight to the conversation
  useEffect(() => {
    const onMessage = (event: MessageEvent) => {
      const data = event.data as { type?: string; incidentId?: string } | null
      if (data?.type === 'open-incident' && data.incidentId) {
        go({ name: 'incidents', incidentId: data.incidentId })
      } else if (data?.type === 'open-chat') {
        go({ name: 'chat' })
      }
    }
    navigator.serviceWorker?.addEventListener('message', onMessage)
    return () => navigator.serviceWorker?.removeEventListener('message', onMessage)
  }, [go])
  return [place, go]
}

// The app opened from the office's answer (?incidente=… or ?chat) starts on that conversation
function openedFrom(): Place | null {
  const params = new URLSearchParams(window.location.search)
  const incidentId = params.get('incidente')
  const chat = params.has('chat')
  if (!incidentId && !chat) {
    return null
  }
  window.history.replaceState(null, '', window.location.pathname)
  return incidentId ? { name: 'incidents', incidentId } : { name: 'chat' }
}
