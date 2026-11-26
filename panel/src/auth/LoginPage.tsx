import { zodResolver } from '@hookform/resolvers/zod'
import { useMutation } from '@tanstack/react-query'
import { ArrowLeft, ArrowRight } from 'lucide-react'
import { useState } from 'react'
import { useForm } from 'react-hook-form'
import { Navigate, useLocation } from 'react-router'
import { z } from 'zod'
import { auth } from '../api/endpoints'
import { useSessionState } from '../api/session'
import { AuthShell, PasswordInput } from './AuthShell'
import { ButtonSpinner, ErrorMessage, Field, Spinner } from '../components/ui'
import { tr } from '../lib/i18n'

const VALID_EMAIL = tr('Escribe un correo válido.', 'Enter a valid email.')

const loginSchema = z.object({
  email: z.email(VALID_EMAIL),
  password: z.string().min(1, tr('Escribe tu contraseña.', 'Enter your password.')),
})

const registerSchema = z.object({
  displayName: z.string().trim().min(1, tr('Escribe tu nombre.', 'Enter your name.')).max(80),
  organizationName: z.string().trim().min(1, tr('Escribe el nombre de la empresa.', 'Enter the company name.')).max(80),
  email: z.email(VALID_EMAIL),
  password: z
    .string()
    .min(12, tr('Al menos 12 caracteres.', 'At least 12 characters.'))
    .max(72, tr('Máximo 72 caracteres.', 'At most 72 characters.')),
  acceptTerms: z.literal(true, {
    error: tr('Hay que aceptar los términos para crear la cuenta.', 'Accept the terms to create the account.'),
  }),
})

const forgotSchema = z.object({
  email: z.email(VALID_EMAIL),
})

type Mode = 'login' | 'register' | 'forgot'

const COPY: Record<Mode, { title: string; lead: string }> = {
  login: {
    title: tr('Bienvenido de nuevo', 'Welcome back'),
    lead: tr('Entra para planificar y seguir las rutas de tu flota.', 'Sign in to plan and follow your fleet’s routes.'),
  },
  register: {
    title: tr('Crea tu cuenta', 'Create your account'),
    lead: tr('Empieza a optimizar las rutas de tu distribuidora hoy.', 'Start optimizing your distribution routes today.'),
  },
  forgot: {
    title: tr('Recupera tu contraseña', 'Recover your password'),
    lead: tr(
      'Escribe el correo de tu cuenta y te enviamos un enlace para elegir una nueva.',
      'Enter your account’s email and we will send you a link to choose a new one.',
    ),
  },
}

/** What the page that set a new password leaves for this one. */
export interface LoginState {
  email?: string
  passwordChanged?: boolean
}

export function LoginPage() {
  const state = useSessionState()
  const location = useLocation()
  const arrived = (location.state ?? {}) as LoginState
  const [mode, setMode] = useState<Mode>('login')
  const [email, setEmail] = useState(arrived.email ?? '')

  if (state.status === 'loading') {
    return <Spinner fullscreen label={tr('Abriendo sesión…', 'Signing in…')} />
  }
  if (state.status === 'signed-in') {
    return <Navigate to="/" replace />
  }
  return (
    <AuthShell title={COPY[mode].title} lead={COPY[mode].lead} formKey={mode}>
      {mode === 'login' && (
        <>
          {arrived.passwordChanged && (
            <p className="alert alert-success">
              {tr('Listo: tu contraseña cambió. Entra con la nueva.', 'Done: your password changed. Sign in with the new one.')}
            </p>
          )}
          <LoginForm email={email} onForgot={(typed) => {
            setEmail(typed)
            setMode('forgot')
          }} />
        </>
      )}
      {mode === 'register' && <RegisterForm />}
      {mode === 'forgot' && <ForgotForm email={email} onBack={() => setMode('login')} />}
      {mode !== 'forgot' && (
        <p className="auth-switch">
          {mode === 'login'
            ? tr('¿Aún no tienes cuenta?', 'No account yet?')
            : tr('¿Ya tienes cuenta?', 'Already have an account?')}{' '}
          <button type="button" className="link" onClick={() => setMode(mode === 'login' ? 'register' : 'login')}>
            {mode === 'login' ? tr('Crear una cuenta', 'Create an account') : tr('Entrar', 'Sign in')}
          </button>
        </p>
      )}
    </AuthShell>
  )
}

function LoginForm({ email, onForgot }: { email: string; onForgot: (typed: string) => void }) {
  const form = useForm({ resolver: zodResolver(loginSchema), defaultValues: { email, password: '' } })
  const login = useMutation({ mutationFn: (values: z.infer<typeof loginSchema>) => auth.login(values.email, values.password) })
  const errors = form.formState.errors
  return (
    <form className="stack" onSubmit={form.handleSubmit((values) => login.mutate(values))} noValidate>
      <Field label={tr('Correo', 'Email')} error={errors.email?.message}>
        <input
          type="email"
          autoComplete="username"
          placeholder={tr('tu@empresa.com', 'you@company.com')}
          autoFocus={!email}
          {...form.register('email')}
        />
      </Field>
      <Field label={tr('Contraseña', 'Password')} error={errors.password?.message}>
        <PasswordInput
          autoComplete="current-password"
          placeholder="••••••••••••"
          autoFocus={!!email}
          {...form.register('password')}
        />
      </Field>
      <button type="button" className="link auth-forgot" onClick={() => onForgot(form.getValues('email'))}>
        {tr('¿Olvidaste tu contraseña?', 'Forgot your password?')}
      </button>
      <ErrorMessage error={login.error} />
      <button type="submit" className="lg block" disabled={login.isPending}>
        {login.isPending ? <ButtonSpinner /> : null}
        {tr('Entrar', 'Sign in')}
        {!login.isPending && <ArrowRight />}
      </button>
    </form>
  )
}

function ForgotForm({ email, onBack }: { email: string; onBack: () => void }) {
  const form = useForm({ resolver: zodResolver(forgotSchema), defaultValues: { email } })
  const request = useMutation({ mutationFn: (values: z.infer<typeof forgotSchema>) => auth.requestPasswordReset(values.email) })
  const errors = form.formState.errors
  if (request.isSuccess) {
    return (
      <div className="stack">
        <div className="alert alert-success">
          <span>
            {tr('Si', 'If')} <strong>{request.variables?.email}</strong>{' '}
            {tr(
              'tiene una cuenta, en unos minutos te llega un correo con el enlace. Funciona una sola vez durante 30 minutos; revisa también la carpeta de spam.',
              'has an account, an email with the link arrives in a few minutes. It works once, for 30 minutes; check the spam folder too.',
            )}
          </span>
        </div>
        <button type="button" className="secondary lg block" onClick={onBack}>
          <ArrowLeft />
          {tr('Volver a entrar', 'Back to sign in')}
        </button>
      </div>
    )
  }
  return (
    <form className="stack" onSubmit={form.handleSubmit((values) => request.mutate(values))} noValidate>
      <Field label={tr('Correo', 'Email')} error={errors.email?.message}>
        <input
          type="email"
          autoComplete="username"
          placeholder={tr('tu@empresa.com', 'you@company.com')}
          autoFocus
          {...form.register('email')}
        />
      </Field>
      <ErrorMessage error={request.error} />
      <button type="submit" className="lg block" disabled={request.isPending}>
        {request.isPending && <ButtonSpinner />}
        {tr('Enviar enlace', 'Send link')}
      </button>
      <button type="button" className="link" onClick={onBack}>
        <ArrowLeft />
        {tr('Volver a entrar', 'Back to sign in')}
      </button>
    </form>
  )
}

function RegisterForm() {
  const form = useForm({
    resolver: zodResolver(registerSchema),
    defaultValues: { displayName: '', organizationName: '', email: '', password: '', acceptTerms: false as unknown as true },
  })
  const register = useMutation({
    mutationFn: (values: z.infer<typeof registerSchema>) =>
      auth.register({ ...values, timeZone: Intl.DateTimeFormat().resolvedOptions().timeZone }),
  })
  const errors = form.formState.errors
  return (
    <form className="stack" onSubmit={form.handleSubmit((values) => register.mutate(values))} noValidate>
      <div className="form-grid" style={{ gridTemplateColumns: 'repeat(auto-fill, minmax(170px, 1fr))' }}>
        <Field label={tr('Tu nombre', 'Your name')} error={errors.displayName?.message}>
          <input autoComplete="name" autoFocus {...form.register('displayName')} />
        </Field>
        <Field label={tr('Empresa', 'Company')} error={errors.organizationName?.message}>
          <input autoComplete="organization" {...form.register('organizationName')} />
        </Field>
      </div>
      <Field label={tr('Correo', 'Email')} error={errors.email?.message}>
        <input
          type="email"
          autoComplete="username"
          placeholder={tr('tu@empresa.com', 'you@company.com')}
          {...form.register('email')}
        />
      </Field>
      <Field
        label={tr('Contraseña', 'Password')}
        error={errors.password?.message}
        hint={tr('Al menos 12 caracteres.', 'At least 12 characters.')}
      >
        <PasswordInput autoComplete="new-password" {...form.register('password')} />
      </Field>
      <label className="check">
        <input type="checkbox" {...form.register('acceptTerms')} />
        <span className="muted">
          {tr(
            'Acepto los términos del servicio y el aviso de privacidad.',
            'I accept the terms of service and the privacy notice.',
          )}
        </span>
      </label>
      {errors.acceptTerms && <span className="field-error">{errors.acceptTerms.message}</span>}
      <ErrorMessage error={register.error} />
      <button type="submit" className="lg block" disabled={register.isPending}>
        {register.isPending && <ButtonSpinner />}
        {tr('Crear cuenta', 'Create account')}
      </button>
    </form>
  )
}
