import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation, useQuery } from '@tanstack/react-query'
import { ArrowLeft, KeyRound } from 'lucide-react'
import { useForm } from 'react-hook-form'
import { Link, useNavigate } from 'react-router'
import { z } from 'zod'
import { auth } from '../api/endpoints'
import { AuthShell, PasswordInput, useFragmentToken } from './AuthShell'
import { ButtonSpinner, ErrorMessage, Field, Spinner } from '../components/ui'
import type { LoginState } from './LoginPage'
import { tr } from '../lib/i18n'

const schema = z
  .object({
    password: z
      .string()
      .min(12, tr('Al menos 12 caracteres.', 'At least 12 characters.'))
      .max(72, tr('Máximo 72 caracteres.', 'At most 72 characters.')),
    repeated: z.string(),
  })
  .refine((values) => values.password === values.repeated, {
    path: ['repeated'],
    message: tr('Las dos contraseñas no coinciden.', 'The two passwords do not match.'),
  })

/**
 * Where the emailed link lands: choose a new password, then sign in with it. The token travels after the #, so it
 * never reaches a server log; the page takes it out of the address bar as soon as it opens.
 */
export function PasswordResetPage() {
  const token = useFragmentToken()
  const navigate = useNavigate()
  const preview = useQuery({
    queryKey: ['password-reset', token],
    queryFn: () => auth.previewPasswordReset(token),
    enabled: !!token,
    retry: false,
    staleTime: Infinity,
  })
  const form = useForm({ resolver: zodResolver(schema), defaultValues: { password: '', repeated: '' } })
  const confirm = useMutation({
    mutationFn: (values: z.infer<typeof schema>) => auth.confirmPasswordReset(token, values.password),
    onSuccess: ({ email }) =>
      navigate('/entrar', { replace: true, state: { email, passwordChanged: true } satisfies LoginState }),
  })
  const errors = form.formState.errors

  if (!token || preview.isError) {
    return (
      <AuthShell
        title={tr('El enlace ya no sirve', 'The link no longer works')}
        lead={tr('Se usó, venció o pediste otro más nuevo.', 'It was used, it expired or you asked for a newer one.')}
      >
        <div className="stack">
          {preview.isError && <ErrorMessage error={preview.error} />}
          <p className="muted">
            {tr(
              'Pide uno nuevo desde la pantalla de entrada con «¿Olvidaste tu contraseña?».',
              'Ask for a new one from the sign-in screen with “Forgot your password?”.',
            )}
          </p>
          <Link to="/entrar" className="button secondary lg block">
            <ArrowLeft />
            {tr('Ir a entrar', 'Go to sign in')}
          </Link>
        </div>
      </AuthShell>
    )
  }
  if (preview.isPending) {
    return <Spinner fullscreen label={tr('Revisando el enlace…', 'Checking the link…')} />
  }
  return (
    <AuthShell
      title={tr('Elige una contraseña nueva', 'Choose a new password')}
      lead={
        <>
          {tr('Para', 'For')} <strong>{preview.data.email}</strong>.{' '}
          {tr(
            'Al guardarla se cierran las sesiones abiertas en otros equipos.',
            'Saving it signs out the sessions open on other devices.',
          )}
        </>
      }
    >
      <form className="stack" onSubmit={form.handleSubmit((values) => confirm.mutate(values))} noValidate>
        <Field
          label={tr('Contraseña nueva', 'New password')}
          error={errors.password?.message}
          hint={tr('Al menos 12 caracteres, variados.', 'At least 12 varied characters.')}
        >
          <PasswordInput autoComplete="new-password" autoFocus {...form.register('password')} />
        </Field>
        <Field label={tr('Repítela', 'Repeat it')} error={errors.repeated?.message}>
          <PasswordInput autoComplete="new-password" {...form.register('repeated')} />
        </Field>
        <ErrorMessage error={confirm.error} />
        <button type="submit" className="lg block" disabled={confirm.isPending}>
          {confirm.isPending ? <ButtonSpinner /> : <KeyRound />}
          {tr('Guardar contraseña', 'Save password')}
        </button>
      </form>
    </AuthShell>
  )
}
