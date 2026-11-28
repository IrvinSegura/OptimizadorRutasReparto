import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Check, Copy, MailPlus, Trash2, UserMinus, Users } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { team } from '../api/endpoints'
import { useSession } from '../api/session'
import type { IssuedInvitation, MemberView, Role } from '../api/types'
import { useToast } from '../components/toast'
import { Badge, ButtonSpinner, Empty, ErrorMessage, Field, Modal, PageHeader, Spinner } from '../components/ui'
import { dateTime, longDate } from '../lib/format'
import { ROLES, canAdminister } from '../lib/labels'
import { tr } from '../lib/i18n'

const ROLE_HINTS: Record<Role, string> = {
  OWNER: tr('Todo, incluido el equipo y quién administra.', 'Everything, including the team and who administers.'),
  ADMIN: tr('Todo lo de la operación, la flota, los avisos y la configuración; invita despachadores y consultas.', 'Everything in operations, the fleet, notices and settings; invites dispatchers and viewers.'),
  DISPATCHER: tr('Planifica, publica y sigue las rutas; captura pedidos y clientes.', 'Plans, publishes and follows the routes; enters orders and customers.'),
  VIEWER: tr('Solo consulta: ve rutas, pedidos y mensajes sin cambiar nada.', 'View only: sees routes, orders and messages without changing anything.'),
}

/** Roles each role may hand out, as the API checks it. */
function assignable(actor: Role): Role[] {
  switch (actor) {
    case 'OWNER':
      return ['ADMIN', 'DISPATCHER', 'VIEWER']
    case 'ADMIN':
      return ['DISPATCHER', 'VIEWER']
    default:
      return []
  }
}

function canRemove(actor: Role, actorId: string, member: MemberView): boolean {
  if (member.userId === actorId || member.role === 'OWNER') {
    return false
  }
  return actor === 'OWNER' || (actor === 'ADMIN' && (member.role === 'DISPATCHER' || member.role === 'VIEWER'))
}

export function invitationLink(token: string): string {
  return `${window.location.origin}/invitacion#${token}`
}

/**
 * Who works in the organization and with what role. The owner changes roles; owner and administrators invite and
 * remove people. An invitation is a link to send however the person prefers; it works once and expires.
 */
export function TeamPage() {
  const session = useSession()
  const queryClient = useQueryClient()
  const toast = useToast()
  const admin = canAdminister(session.role)
  const members = useQuery({ queryKey: ['team', 'members'], queryFn: team.members })
  const pending = useQuery({ queryKey: ['team', 'invitations'], queryFn: team.invitations, enabled: admin })
  const [inviting, setInviting] = useState(false)
  const [removing, setRemoving] = useState<MemberView | null>(null)
  const refresh = () => queryClient.invalidateQueries({ queryKey: ['team'] })

  const changeRole = useMutation({
    mutationFn: ({ userId, role }: { userId: string; role: Role }) => team.changeRole(userId, role),
    onSuccess: () => {
      toast.success(
        tr('Rol actualizado', 'Role updated'),
        tr('Aplica la próxima vez que esa persona entre o renueve su sesión.', 'It applies the next time that person signs in or renews their session.'),
      )
      void refresh()
    },
  })
  const revoke = useMutation({
    mutationFn: team.revoke,
    onSuccess: () => {
      toast.success(tr('Invitación retirada', 'Invitation withdrawn'), tr('Su enlace ya no funciona.', 'Its link no longer works.'))
      void refresh()
    },
  })

  return (
    <section className="page">
      <PageHeader
        title={tr('Equipo', 'Team')}
        description={tr('Quién entra al panel y qué puede hacer. Los choferes no van aquí: se dan de alta en Flota y entran con su app.', 'Who gets into the panel and what they can do. Drivers do not go here: they are added in Fleet and sign in with their app.')}
        actions={
          admin && (
            <button type="button" onClick={() => setInviting(true)}>
              <MailPlus />
              {tr('Invitar a alguien', 'Invite someone')}
            </button>
          )
        }
      />
      <ErrorMessage error={members.error ?? changeRole.error} />
      {members.isPending ? (
        <Spinner />
      ) : (
        <div className="table-card">
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">{tr('Nombre', 'Name')}</th>
                  <th scope="col">{tr('Rol', 'Role')}</th>
                  <th scope="col">{tr('Desde', 'Since')}</th>
                  <th scope="col">
                    <span className="sr-only">{tr('Acciones', 'Actions')}</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {(members.data ?? []).map((member) => {
                  const editable = session.role === 'OWNER' && member.role !== 'OWNER' && member.userId !== session.userId
                  return (
                    <tr key={member.userId}>
                      <td>
                        <span className="cell-stack">
                          <strong className="clip">
                            {member.displayName}
                            {member.userId === session.userId && tr(' (tú)', ' (you)')}
                          </strong>
                          <span className="cell-sub clip">{member.email}</span>
                        </span>
                      </td>
                      <td>
                        {editable ? (
                          <select
                            aria-label={tr(`Rol de ${member.displayName}`, `${member.displayName}’s role`)}
                            value={member.role}
                            disabled={changeRole.isPending}
                            onChange={(event) =>
                              changeRole.mutate({ userId: member.userId, role: event.target.value as Role })
                            }
                          >
                            {assignable('OWNER').map((role) => (
                              <option key={role} value={role}>
                                {ROLES[role]}
                              </option>
                            ))}
                          </select>
                        ) : (
                          <Badge tone={member.role === 'OWNER' ? 'info' : 'neutral'}>{ROLES[member.role]}</Badge>
                        )}
                      </td>
                      <td className="capitalize">{longDate(member.joinedAt.slice(0, 10))}</td>
                      <td className="num">
                        {canRemove(session.role, session.userId, member) && (
                          <button
                            type="button"
                            className="icon-button"
                            title={tr('Quitar del equipo', 'Remove from the team')}
                            aria-label={tr(`Quitar a ${member.displayName} del equipo`, `Remove ${member.displayName} from the team`)}
                            onClick={() => setRemoving(member)}
                          >
                            <UserMinus />
                          </button>
                        )}
                      </td>
                    </tr>
                  )
                })}
              </tbody>
            </table>
          </div>
        </div>
      )}

      <section className="card stack">
        <header className="card-header">
          <h2>{tr('Qué puede hacer cada rol', 'What each role can do')}</h2>
        </header>
        <dl className="facts">
          {(Object.keys(ROLE_HINTS) as Role[]).map((role) => (
            <div key={role} style={{ display: 'contents' }}>
              <dt>{ROLES[role]}</dt>
              <dd>{ROLE_HINTS[role]}</dd>
            </div>
          ))}
        </dl>
      </section>

      {admin && (
        <section className="card stack">
          <header className="card-header">
            <h2>{tr('Invitaciones pendientes', 'Pending invitations')}</h2>
            <p>{tr('Cada enlace funciona una vez y vence a los 7 días. Retíralo si lo mandaste a quien no era.', 'Each link works once and expires after 7 days. Withdraw it if you sent it to the wrong person.')}</p>
          </header>
          <ErrorMessage error={pending.error ?? revoke.error} />
          {pending.isPending ? (
            <Spinner />
          ) : (pending.data ?? []).length === 0 ? (
            <Empty icon={Users}>{tr('No hay invitaciones esperando respuesta.', 'No invitations awaiting a reply.')}</Empty>
          ) : (
            <ul className="list">
              {(pending.data ?? []).map((invitation) => (
                <li key={invitation.id} className="list-row">
                  <span className="grow">
                    <strong>{invitation.email}</strong>
                    <small className="muted">
                      {' '}
                      · {ROLES[invitation.role]} · {tr('vence', 'expires')} {dateTime(invitation.expiresAt)}
                    </small>
                  </span>
                  <button
                    type="button"
                    className="secondary sm danger"
                    disabled={revoke.isPending}
                    onClick={() => revoke.mutate(invitation.id)}
                  >
                    <Trash2 />
                    {tr('Retirar', 'Withdraw')}
                  </button>
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {inviting && (
        <InviteDialog
          actor={session.role}
          onClose={() => setInviting(false)}
          onInvited={() => void refresh()}
        />
      )}
      {removing && (
        <RemoveDialog
          member={removing}
          onClose={() => setRemoving(null)}
          onRemoved={() => {
            setRemoving(null)
            void refresh()
          }}
        />
      )}
    </section>
  )
}

function InviteDialog({ actor, onClose, onInvited }: { actor: Role; onClose: () => void; onInvited: () => void }) {
  const roles = assignable(actor)
  const [email, setEmail] = useState('')
  const [role, setRole] = useState<Role>(roles.includes('DISPATCHER') ? 'DISPATCHER' : roles[0])
  const [copied, setCopied] = useState(false)
  const invite = useMutation({
    mutationFn: () => team.invite(email.trim(), role),
    onSuccess: onInvited,
  })
  const issued: IssuedInvitation | undefined = invite.data
  const link = issued ? invitationLink(issued.token) : ''

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (email.trim()) {
      invite.mutate()
    }
  }
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(link)
      setCopied(true)
    } catch {
      setCopied(false)
    }
  }

  return (
    <Modal
      title={tr('Invitar a alguien', 'Invite someone')}
      description={tr('Le mandas el enlace por donde prefieras: WhatsApp, correo…', 'Send them the link however you prefer: WhatsApp, email…')}
      icon={MailPlus}
      onClose={onClose}
    >
      {issued ? (
        <div className="stack">
          <p className="alert alert-success">
            {tr('Listo. Manda este enlace a', 'Done. Send this link to')} <strong>{issued.invitation.email}</strong>
            {tr('; solo se muestra esta vez.', '; it is shown only this once.')}
          </p>
          <Field label={tr('Enlace de invitación', 'Invitation link')}>
            <input readOnly value={link} onFocus={(event) => event.target.select()} />
          </Field>
          <div className="actions">
            <button type="button" className="secondary" onClick={onClose}>
              {tr('Listo', 'Done')}
            </button>
            <button type="button" onClick={() => void copy()}>
              {copied ? <Check /> : <Copy />}
              {copied ? tr('Copiado', 'Copied') : tr('Copiar enlace', 'Copy link')}
            </button>
          </div>
        </div>
      ) : (
        <form className="stack" onSubmit={submit}>
          <Field label={tr('Correo', 'Email')}>
            <input
              type="email"
              autoFocus
              required
              maxLength={254}
              value={email}
              onChange={(event) => setEmail(event.target.value)}
            />
          </Field>
          <Field label={tr('Rol', 'Role')} hint={ROLE_HINTS[role]}>
            <select value={role} onChange={(event) => setRole(event.target.value as Role)}>
              {roles.map((value) => (
                <option key={value} value={value}>
                  {ROLES[value]}
                </option>
              ))}
            </select>
          </Field>
          <ErrorMessage error={invite.error} />
          <div className="actions">
            <button type="button" className="secondary" onClick={onClose}>
              {tr('Cancelar', 'Cancel')}
            </button>
            <button type="submit" disabled={invite.isPending || !email.trim()}>
              {invite.isPending ? <ButtonSpinner /> : <MailPlus />}
              {tr('Crear enlace', 'Create link')}
            </button>
          </div>
        </form>
      )}
    </Modal>
  )
}

function RemoveDialog({ member, onClose, onRemoved }: { member: MemberView; onClose: () => void; onRemoved: () => void }) {
  const toast = useToast()
  const remove = useMutation({
    mutationFn: () => team.remove(member.userId),
    onSuccess: () => {
      toast.success(
        tr('Quitado del equipo', 'Removed from the team'),
        tr(`${member.displayName} ya no entra a esta empresa.`, `${member.displayName} no longer gets into this company.`),
      )
      onRemoved()
    },
  })
  return (
    <Modal title={tr(`¿Quitar a ${member.displayName}?`, `Remove ${member.displayName}?`)} icon={UserMinus} tone="danger" onClose={onClose}>
      <div className="stack">
        <p>
          {tr(
            'Deja de entrar a esta empresa en cuanto venza su sesión actual. Su cuenta sigue existiendo y puedes volver a invitarlo cuando quieras.',
            'They stop getting into this company as soon as their current session expires. Their account still exists and you can invite them again whenever you want.',
          )}
        </p>
        <ErrorMessage error={remove.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="button" className="danger" disabled={remove.isPending} onClick={() => remove.mutate()}>
            {remove.isPending ? <ButtonSpinner /> : <UserMinus />}
            {tr('Quitar', 'Remove')}
          </button>
        </div>
      </div>
    </Modal>
  )
}
