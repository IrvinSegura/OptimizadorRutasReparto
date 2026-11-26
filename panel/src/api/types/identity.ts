// Sessions, the team and its invitations, and the drivers' phones.

export type Role = 'OWNER' | 'ADMIN' | 'DISPATCHER' | 'VIEWER'

export interface SessionResponse {
  accessToken: string
  accessTokenExpiresAt: string
  userId: string
  organizationId: string
  role: Role
}

export interface OperatorProfile {
  id: string
  email: string
  displayName: string
  termsVersion: string
  termsAccepted: boolean
}

/** Someone in the organization's team. */
export interface MemberView {
  userId: string
  email: string
  displayName: string
  role: Role
  joinedAt: string
}

export interface InvitationView {
  id: string
  email: string
  role: Role
  createdAt: string
  expiresAt: string
}

/** The token is shown this once: the link to send is built from it. */
export interface IssuedInvitation {
  invitation: InvitationView
  token: string
}

export interface InvitationPreview {
  organizationName: string
  email: string
  role: Role
  /** Ask for the existing password, or for a name and a new password */
  accountExists: boolean
}

export interface OrganizationMembership {
  organizationId: string
  organizationName: string
  role: Role
}

export interface DeviceView {
  id: string
  name: string | null
  activatedAt: string | null
  lastSeenAt: string | null
  revokedAt: string | null
}

export interface DeviceActivation {
  token: string
  expiresAt: string
}
