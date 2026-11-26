import { useQuery, useQueryClient } from '@tanstack/react-query'
import { createContext, useContext, useEffect, useState, type ReactNode } from 'react'
import { auth, organization } from './endpoints'
import { setOrganizationZone } from '../lib/format'
import { currentSession, onSessionChange, refreshSession } from './http'
import type { OrganizationView, SessionResponse } from './types'

type SessionState =
  | { status: 'loading' }
  | { status: 'anonymous' }
  | { status: 'signed-in'; session: SessionResponse }

const SessionContext = createContext<SessionState>({ status: 'loading' })

/**
 * Restores the session from the refresh cookie when the panel opens, and follows every later change: login, logout,
 * or a refresh that failed because the session ended.
 */
export function SessionProvider({ children }: { children: ReactNode }) {
  const queryClient = useQueryClient()
  const [state, setState] = useState<SessionState>({ status: 'loading' })

  useEffect(() => {
    const unsubscribe = onSessionChange((session) => {
      setState(session ? { status: 'signed-in', session } : { status: 'anonymous' })
      if (!session) {
        queryClient.clear()
      }
    })
    let retry: ReturnType<typeof setTimeout> | undefined
    // The server may be restarting when the panel opens: try again a few times before asking to sign in
    const restore = (attempt: number) => {
      refreshSession().catch(() => {
        if (attempt < 5) {
          retry = setTimeout(() => restore(attempt + 1), 2_000 * (attempt + 1))
        } else {
          setState({ status: 'anonymous' })
        }
      })
    }
    if (currentSession()) {
      setState({ status: 'signed-in', session: currentSession()! })
    } else {
      restore(0)
    }
    return () => {
      clearTimeout(retry)
      unsubscribe()
    }
  }, [queryClient])

  return <SessionContext.Provider value={state}>{children}</SessionContext.Provider>
}

export function useSessionState(): SessionState {
  return useContext(SessionContext)
}

/** The signed-in operator's session; only for screens behind the sign-in. */
export function useSession(): SessionResponse {
  const state = useSessionState()
  if (state.status !== 'signed-in') {
    throw new Error('No session')
  }
  return state.session
}

export function useProfile() {
  return useQuery({ queryKey: ['me'], queryFn: auth.me, staleTime: 5 * 60_000 })
}

export function useOrganization(): OrganizationView | undefined {
  return useQuery({
    queryKey: ['organization'],
    queryFn: async () => {
      const found = await organization.get()
      setOrganizationZone(found.timeZone)
      return found
    },
    staleTime: 10 * 60_000,
  }).data
}
