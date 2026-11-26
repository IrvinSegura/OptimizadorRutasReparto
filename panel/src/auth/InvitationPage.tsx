import { useMutation, useQuery } from '@tanstack/react-query'
import { ArrowLeft, UserPlus } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router'
import { invitations } from '../api/endpoints'
import { AuthShell, PasswordInput, useFragmentToken } from './AuthShell'
import { ButtonSpinner, ErrorMessage, Field, Spinner } from '../components/ui'
import { ROLES } from '../lib/labels'
import { tr } from '../lib/i18n'

/**
 * Where an invitation link lands. Whoever already has an account confirms it with their password; anyone else
 * creates one for the invited email, which the link vouches for. Either way they end up signed in to the
 * organization that invited them.
 */
export function InvitationPage() {
  const token = useFragmentToken()
  const navigate = useNavigate()
  const preview = useQuery({
    queryKey: ['invitation', token],
    queryFn: () => invitations.preview(token),
    enabled: !!token,
    retry: false,
    staleTime: Infinity,
  })
  const [displayName, setDisplayName] = useState('')
  const [password, setPassword] = useState('')
  const [acceptTerms, setAcceptTerms] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  const accept = useMutation({
    mutationFn: () =>
      invitations.accept({
        token,
        displayName: preview.data?.accountExists ? null : displayName.trim(),
        password,
        acceptTerms: preview.data?.accountExists ? undefined : acceptTerms,
      }),
    onSuccess: () => navigate('/inicio', { replace: true }),
  })

  if (!token || preview.isError) {
    return (
      <AuthShell
        title={tr('La invitación ya no sirve', 'The invitation no longer works')}
        lead={tr('Se usó, venció o la retiraron.', 'It was used, it expired or it was withdrawn.')}
      >
        <div className="stack">
          {preview.isError && <ErrorMessage error={preview.error} />}
          <p className="muted">{tr('Pide a quien te invitó que te mande un enlace nuevo.', 'Ask whoever invited you to send you a new link.')}</p>
          <Link to="/entrar" className="button secondary lg block">
            <ArrowLeft />
            {tr('Ir a entrar', 'Go to sign in')}
          </Link>
        </div>
      </AuthShell>
    )
  }
  if (preview.isPending) {
    return <Spinner fullscreen label={tr('Revisando la invitación…', 'Checking the invitation…')} />
  }
  const invite = preview.data
  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (!invite.accountExists && !displayName.trim()) {
      setProblem(tr('Escribe tu nombre.', 'Enter your name.'))
    } else if (!password) {
      setProblem(tr('Escribe la contraseña.', 'Enter the password.'))
    } else if (!invite.accountExists && password.length < 12) {
      setProblem(tr('La contraseña necesita al menos 12 caracteres.', 'The password needs at least 12 characters.'))
    } else if (!invite.accountExists && !acceptTerms) {
      setProblem(tr('Hay que aceptar los términos para crear la cuenta.', 'Accept the terms to create the account.'))
    } else {
      setProblem(null)
      accept.mutate()
    }
  }
  return (
    <AuthShell
      title={tr(`Únete a ${invite.organizationName}`, `Join ${invite.organizationName}`)}
      lead={
        <>
          {tr('Te invitaron como', 'You were invited as')} <strong>{ROLES[invite.role]}</strong>{' '}
          {tr('con el correo', 'with the email')} <strong>{invite.email}</strong>.
        </>
      }
    >
      <form className="stack" onSubmit={submit} noValidate>
        {invite.accountExists ? (
          <Field
            label={tr('Tu contraseña', 'Your password')}
            hint={tr('Ya tienes cuenta con este correo: confirma que eres tú.', 'You already have an account with this email: confirm it is you.')}
          >
            <PasswordInput
              autoComplete="current-password"
              autoFocus
              value={password}
              onChange={(event) => setPassword(event.target.value)}
            />
          </Field>
        ) : (
          <>
            <Field label={tr('Tu nombre', 'Your name')}>
              <input
                autoComplete="name"
                autoFocus
                maxLength={80}
                value={displayName}
                onChange={(event) => setDisplayName(event.target.value)}
              />
            </Field>
            <Field label={tr('Elige una contraseña', 'Choose a password')} hint={tr('Al menos 12 caracteres.', 'At least 12 characters.')}>
              <PasswordInput
                autoComplete="new-password"
                maxLength={72}
                value={password}
                onChange={(event) => setPassword(event.target.value)}
              />
            </Field>
            <label className="check">
              <input type="checkbox" checked={acceptTerms} onChange={(event) => setAcceptTerms(event.target.checked)} />
              <span className="muted">
                {tr('Acepto los términos del servicio y el aviso de privacidad.', 'I accept the terms of service and the privacy notice.')}
              </span>
            </label>
          </>
        )}
        {problem && <span className="field-error">{problem}</span>}
        <ErrorMessage error={accept.error} />
        <button type="submit" className="lg block" disabled={accept.isPending}>
          {accept.isPending ? <ButtonSpinner /> : <UserPlus />}
          {tr('Unirme', 'Join')}
        </button>
        {invite.accountExists && (
          <Link to="/entrar" className="link">
            {tr(
              '¿Olvidaste tu contraseña? Recupérala y vuelve a abrir este enlace.',
              'Forgot your password? Recover it and open this link again.',
            )}
          </Link>
        )}
      </form>
    </AuthShell>
  )
}
