import { CSRF_HEADERS, api, setSession } from '../http'
import type {
  DeviceActivation,
  DeviceView,
  InvitationPreview,
  InvitationView,
  IssuedInvitation,
  MemberView,
  OperatorProfile,
  OrganizationMembership,
  Role,
  SessionResponse,
} from '../types'

export const auth = {
  async login(email: string, password: string): Promise<SessionResponse> {
    const session = await api<SessionResponse>('/api/v1/auth/login', {
      json: { email, password },
    })
    setSession(session)
    return session
  },
  async register(body: {
    email: string
    password: string
    displayName: string
    organizationName: string
    timeZone?: string
    acceptTerms: boolean
  }): Promise<SessionResponse> {
    const session = await api<SessionResponse>('/api/v1/auth/register', {
      json: body,
    })
    setSession(session)
    return session
  },
  async logout(): Promise<void> {
    try {
      await api('/api/v1/auth/logout', {
        method: 'POST',
        headers: CSRF_HEADERS,
      })
    } finally {
      setSession(null)
    }
  },
  me: () => api<OperatorProfile>('/api/v1/me'),
  acceptTerms: (version: string) => api<void>('/api/v1/me/terms-acceptance', { json: { version } }),
  /** Answers the same whether the email has an account or not */
  requestPasswordReset: (email: string) => api<void>('/api/v1/auth/password-reset', { json: { email } }),
  /** The account a reset link belongs to; fails once the link no longer works */
  previewPasswordReset: (token: string) =>
    api<{ email: string }>('/api/v1/auth/password-reset/preview', {
      json: { token },
    }),
  confirmPasswordReset: (token: string, password: string) =>
    api<{ email: string }>('/api/v1/auth/password-reset/confirmation', {
      json: { token, password },
    }),
  /** Every organization the operator belongs to */
  organizations: () => api<OrganizationMembership[]>('/api/v1/me/organizations'),
  async switchOrganization(organizationId: string): Promise<SessionResponse> {
    const session = await api<SessionResponse>('/api/v1/auth/organization-switch', {
      json: { organizationId },
      headers: CSRF_HEADERS,
    })
    setSession(session)
    return session
  },
}

/** Joining an organization from an invitation link, before signing in. */
export const invitations = {
  preview: (token: string) => api<InvitationPreview>('/api/v1/invitations/preview', { json: { token } }),
  async accept(body: {
    token: string
    displayName?: string | null
    password: string
    acceptTerms?: boolean
  }): Promise<SessionResponse> {
    const session = await api<SessionResponse>('/api/v1/invitations/acceptance', { json: body })
    setSession(session)
    return session
  },
}

export const team = {
  members: () => api<MemberView[]>('/api/v1/organization/members'),
  changeRole: (userId: string, role: Role) =>
    api<void>(`/api/v1/organization/members/${userId}/role`, {
      method: 'PUT',
      json: { role },
    }),
  remove: (userId: string) => api<void>(`/api/v1/organization/members/${userId}`, { method: 'DELETE' }),
  invitations: () => api<InvitationView[]>('/api/v1/organization/invitations'),
  invite: (email: string, role: Role) =>
    api<IssuedInvitation>('/api/v1/organization/invitations', {
      json: { email, role },
    }),
  revoke: (id: string) => api<void>(`/api/v1/organization/invitations/${id}`, { method: 'DELETE' }),
}

export const driverDevices = {
  list: (driverId: string) => api<DeviceView[]>(`/api/v1/drivers/${driverId}/devices`),
  activation: (driverId: string) =>
    api<DeviceActivation>(`/api/v1/drivers/${driverId}/devices/activation`, {
      method: 'POST',
    }),
  revoke: (driverId: string, deviceId: string) =>
    api<void>(`/api/v1/drivers/${driverId}/devices/${deviceId}`, {
      method: 'DELETE',
    }),
}
