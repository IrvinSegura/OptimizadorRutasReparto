import { ArrowRight, PackageCheck, Route, ShieldCheck, WifiOff } from 'lucide-react'
import { useState, type FormEvent, type ReactNode } from 'react'
import { ApiError, DeviceRevokedError, OfflineError, activate, login, rememberPin } from '../api/client'
import { isNative, serverOfLink } from '../device/native'
import { ErrorText, Field, Spinner } from '../components/ui'
import { db, type Device } from '../offline/db'
import { pinMatches, pinProblem } from '../device/pin'

const MAX_OFFLINE_ATTEMPTS = 5

function tokenFromUrl(): string {
  return new URLSearchParams(window.location.search).get('token') ?? ''
}

/**
 * The code from what the driver pasted: the code alone, or the whole link from the office (the installed app does
 * not open from it, so it is copied in).
 */
export function activationCode(pasted: string): string {
  const text = pasted.trim()
  try {
    return new URL(text).searchParams.get('token')?.trim() || text
  } catch {
    return text
  }
}

function messageOf(error: unknown): string {
  if (error instanceof OfflineError) {
    return 'Necesitas señal para activar el teléfono'
  }
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'INVALID_ACTIVATION':
        return 'El enlace ya se usó o caducó; pide uno nuevo en la oficina'
      case 'WEAK_PIN':
        return error.message
      default:
        return error.message
    }
  }
  return error instanceof Error ? error.message : String(error)
}

function AccessLayout({ title, text, children }: { title: ReactNode; text: string; children: ReactNode }) {
  return (
    <div className="access">
      <header className="access-hero">
        <div className="brand">
          <img src="/icon.svg" alt="" />
          Mi ruta
        </div>
        <h1>{title}</h1>
        <p>{text}</p>
        <ul className="access-points">
          <li>
            <Route />
            Tu ruta del día, en orden y con horarios
          </li>
          <li>
            <PackageCheck />
            Entregas con foto, firma y cobro
          </li>
          <li>
            <WifiOff />
            Sigue funcionando sin señal
          </li>
        </ul>
      </header>
      <main className="access-body">
        <div className="access-panel">
          {children}
          <p className="access-foot">
            <ShieldCheck />
            Acceso protegido con tu PIN
          </p>
        </div>
      </main>
    </div>
  )
}

/**
 * First use: the link from the office links this phone to the driver, who chooses a PIN.
 */
export function ActivateScreen({ onDone }: { onDone: () => void }) {
  const [token, setToken] = useState(tokenFromUrl)
  const [pin, setPin] = useState('')
  const [confirm, setConfirm] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    const problem = pinProblem(pin) ?? (pin !== confirm ? 'Los PIN no coinciden' : null)
    if (problem) {
      setError(problem)
      return
    }
    setBusy(true)
    setError(null)
    try {
      // The installed app talks to the server the link came from; the browser is already on it
      const linkServer = isNative ? serverOfLink(token) : null
      await activate(activationCode(token), pin, navigator.userAgent.slice(0, 200), linkServer)
      // The token is single use: keep it out of the history
      window.history.replaceState(null, '', '/')
      onDone()
    } catch (failure) {
      setError(messageOf(failure))
    } finally {
      setBusy(false)
    }
  }

  return (
    <AccessLayout
      title={
        <>
          Activa tu <em>teléfono</em>
        </>
      }
      text={
        tokenFromUrl()
          ? 'Este teléfono quedará ligado a tu cuenta, de chofer o de vendedor.'
          : 'Abre el enlace que te dieron en la oficina o pega aquí el enlace o el código.'
      }
    >
      <form className="card stack" onSubmit={(event) => void submit(event)}>
        {!tokenFromUrl() && (
          <Field label="Enlace o código de activación">
            <input value={token} onChange={(event) => setToken(event.target.value)} autoComplete="off" required />
          </Field>
        )}
        <Field label="Elige un PIN" hint="De 4 a 8 números. Lo pedirá la app cada vez que la abras.">
          <input
            className="pin-input"
            value={pin}
            onChange={(event) => setPin(event.target.value)}
            inputMode="numeric"
            type="password"
            autoComplete="new-password"
            maxLength={8}
            required
          />
        </Field>
        <Field label="Repite el PIN">
          <input
            className="pin-input"
            value={confirm}
            onChange={(event) => setConfirm(event.target.value)}
            inputMode="numeric"
            type="password"
            autoComplete="new-password"
            maxLength={8}
            required
          />
        </Field>
        {error && <ErrorText>{error}</ErrorText>}
        <button className="lg block" disabled={busy || !token.trim()} aria-busy={busy}>
          {busy ? <Spinner /> : null}
          {busy ? 'Activando…' : 'Activar'}
          {!busy && <ArrowRight />}
        </button>
        {!busy && !token.trim() && <p className="button-hint">Pega el enlace o el código de activación para continuar.</p>}
      </form>
    </AccessLayout>
  )
}

/**
 * Every time the app opens: the PIN unlocks it, without signal if need be. After several wrong tries only the
 * server can confirm the PIN.
 */
export function UnlockScreen({ device, onUnlock }: { device: Device; onUnlock: () => void }) {
  const [pin, setPin] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const lockedOffline = device.failedPins >= MAX_OFFLINE_ATTEMPTS

  const submit = async (event: FormEvent) => {
    event.preventDefault()
    setBusy(true)
    setError(null)
    try {
      if (lockedOffline) {
        await login(pin)
      } else if (!(await pinMatches(pin, device.pinHash, device.pinSalt))) {
        await db.meta.update('device', { failedPins: device.failedPins + 1 })
        setError('PIN incorrecto')
        return
      }
      await db.meta.update('device', { failedPins: 0 })
      rememberPin(pin)
      onUnlock()
    } catch (failure) {
      if (failure instanceof DeviceRevokedError) {
        setError(failure.message)
      } else if (failure instanceof OfflineError) {
        setError('Demasiados intentos: necesitas señal para comprobar el PIN')
      } else if (failure instanceof ApiError && failure.code === 'DEVICE_LOCKED') {
        setError('Demasiados PIN incorrectos: espera unos minutos e intenta de nuevo')
      } else if (failure instanceof ApiError && failure.status === 401) {
        setError('PIN incorrecto')
      } else {
        setError(messageOf(failure))
      }
    } finally {
      setBusy(false)
      setPin('')
    }
  }

  return (
    <AccessLayout
      title={
        <>
          Hola, <em>{device.driverName.split(' ')[0]}</em>
        </>
      }
      text="Escribe tu PIN para ver la ruta de hoy."
    >
      <form className="card stack" onSubmit={(event) => void submit(event)}>
        <Field label="Tu PIN">
          <input
            className="pin-input"
            value={pin}
            onChange={(event) => setPin(event.target.value)}
            inputMode="numeric"
            type="password"
            autoComplete="current-password"
            maxLength={8}
            autoFocus
            required
          />
        </Field>
        {lockedOffline && <p className="muted">Por seguridad, este intento se comprueba con el servidor.</p>}
        {error && <ErrorText>{error}</ErrorText>}
        <button className="lg block" disabled={busy || pin.length < 4} aria-busy={busy}>
          {busy ? <Spinner /> : null}
          {busy ? 'Comprobando…' : 'Entrar'}
          {!busy && <ArrowRight />}
        </button>
      </form>
    </AccessLayout>
  )
}
