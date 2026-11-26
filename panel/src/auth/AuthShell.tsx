import { Activity, Eye, EyeOff, ShieldCheck, Smartphone, Waypoints } from 'lucide-react'
import { useEffect, useState, type ComponentProps, type ReactNode } from 'react'
import { tr } from '../lib/i18n'
import { TruckScene } from './TruckScene'

const POINTS = [
  {
    icon: Waypoints,
    title: tr('Rutas óptimas en segundos', 'Optimal routes in seconds'),
    text: tr(
      'Capacidad, horarios de cada tienda y jornada de cada chofer.',
      'Capacity, each store’s hours and each driver’s workday.',
    ),
  },
  {
    icon: Smartphone,
    title: tr('El chofer, aunque no tenga señal', 'The driver, even without signal'),
    text: tr(
      'Foto, firma y cobro en cada entrega; sincroniza al volver.',
      'Photo, signature and payment at each delivery; syncs when back online.',
    ),
  },
  {
    icon: Activity,
    title: tr('Monitoreo en vivo', 'Live monitoring'),
    text: tr(
      'Camiones en el mapa, ETA recalculada y alertas de retraso.',
      'Trucks on the map, recalculated ETAs and delay alerts.',
    ),
  },
]

/**
 * The frame of every screen before signing in: the form on one side and the illustration on the other.
 */
export function AuthShell({
  title,
  lead,
  children,
  formKey,
}: {
  title: string
  lead: ReactNode
  children: ReactNode
  /** Changing it replays the form's entrance, e.g. when switching between sign-in and sign-up */
  formKey?: string
}) {
  return (
    <div className="auth">
      <main className="auth-panel">
        <div className="auth-brand">
          <img src="/favicon.svg" alt="" width={34} height={34} />
          {tr('Planeador de rutas', 'Route planner')}
        </div>
        <div className="auth-form" key={formKey}>
          <header>
            <h1>{title}</h1>
            <p>{lead}</p>
          </header>
          {children}
        </div>
        <p className="auth-foot">
          <ShieldCheck size={13} />
          {tr('Sesión cifrada · tus datos son solo de tu empresa', 'Encrypted session · your data belongs to your company only')}
        </p>
      </main>

      <aside className="auth-art">
        <svg aria-hidden className="clip-defs">
          {/* A diagonal from the top edge to the left edge: the corner above it is cut away in cloud puffs */}
          <clipPath id="auth-cloud-cut" clipPathUnits="objectBoundingBox">
            <path d="M0.46,0 L1,0 L1,1 L0,1 L0,0.66 C-0.041,0.631 0.036,0.521 0.077,0.55 C0.019,0.51 0.096,0.4 0.153,0.44
              C0.116,0.414 0.193,0.304 0.23,0.33 C0.177,0.293 0.253,0.183 0.307,0.22 C0.266,0.191 0.342,0.081 0.383,0.11
              C0.334,0.076 0.411,-0.034 0.46,0 Z" />
          </clipPath>
          {/* Phones and tablets: a banner on top, its bottom edge cut the same way */}
          <clipPath id="auth-cloud-cut-banner" clipPathUnits="objectBoundingBox">
            <path d="M0,0 L1,0 L1,0.7 C1.004,0.758 0.861,0.795 0.857,0.737 C0.862,0.815 0.719,0.852 0.714,0.774
              C0.718,0.828 0.575,0.865 0.571,0.811 C0.576,0.884 0.433,0.921 0.429,0.849 C0.432,0.907 0.289,0.944 0.286,0.886
              C0.29,0.953 0.147,0.991 0.143,0.923 C0.146,0.976 0.003,1.013 0,0.96 Z" />
          </clipPath>
        </svg>
        {/* The shadow goes on a wrapper: a clipped element cannot cast its own outside the clip */}
        <div className="auth-art-shadow">
          <div className="auth-art-image">
            <TruckScene />
          </div>
        </div>
        <div className="auth-art-copy">
          <h2>
            {tr('Cada camión, por la', 'Every truck, on the')} <em>{tr('mejor ruta', 'best route')}</em>{' '}
            {tr('del día.', 'of the day.')}
          </h2>
          <ul className="auth-points">
            {POINTS.map(({ icon: Icon, title: point, text }) => (
              <li key={point}>
                <span>
                  <Icon />
                </span>
                <div>
                  <strong>{point}</strong>
                  <small>{text}</small>
                </div>
              </li>
            ))}
          </ul>
        </div>
      </aside>
    </div>
  )
}

export function PasswordInput(props: ComponentProps<'input'>) {
  const [visible, setVisible] = useState(false)
  return (
    <span className="password-field">
      <input {...props} type={visible ? 'text' : 'password'} />
      <button
        type="button"
        className="icon-button"
        onClick={() => setVisible((value) => !value)}
        aria-label={visible ? tr('Ocultar contraseña', 'Hide password') : tr('Mostrar contraseña', 'Show password')}
        tabIndex={-1}
      >
        {visible ? <EyeOff /> : <Eye />}
      </button>
    </span>
  )
}

/**
 * Reads the secret a link carries after the # once, then takes it out of the address bar, so it does not stay in the
 * history or get copied along with the address.
 */
export function useFragmentToken(): string {
  const [token] = useState(() => decodeURIComponent(window.location.hash.replace(/^#/, '')).trim())
  // After rendering, so a second render (React's strict mode) still finds it
  useEffect(() => {
    if (window.location.hash) {
      window.history.replaceState(window.history.state, '', window.location.pathname + window.location.search)
    }
  }, [])
  return token
}
