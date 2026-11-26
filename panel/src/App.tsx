import { lazy, type ComponentType, type ReactNode } from 'react'
import { Navigate, Route, Routes, useLocation } from 'react-router'
import { useSessionState } from './api/session'
import { Layout } from './components/Layout'
import { Spinner } from './components/ui'
import { InvitationPage } from './auth/InvitationPage'
import { LoginPage } from './auth/LoginPage'
import { PasswordResetPage } from './auth/PasswordResetPage'
import { tr } from './lib/i18n'

/** A screen loaded the first time it opens; the Layout's Suspense shows a spinner meanwhile. */
function screen<K extends string>(load: () => Promise<Record<K, ComponentType>>, name: K) {
  return lazy(() => load().then((module) => ({ default: module[name] })))
}

// Each screen is its own chunk, so the first load brings only the sign-in and the frame. The map library, about
// 1 MB, comes with the first screen that draws a map
const HomePage = screen(() => import('./home/HomePage'), 'HomePage')
const PlansPage = screen(() => import('./planner/PlansPage'), 'PlansPage')
const PlannerPage = screen(() => import('./planner/PlannerPage'), 'PlannerPage')
const MonitoringPage = screen(() => import('./monitoring/MonitoringPage'), 'MonitoringPage')
const RoutePage = screen(() => import('./monitoring/RoutePage'), 'RoutePage')
const MessagesPage = screen(() => import('./messages/MessagesPage'), 'MessagesPage')
const OrdersPage = screen(() => import('./orders/OrdersPage'), 'OrdersPage')
const SalesPage = screen(() => import('./sales/SalesPage'), 'SalesPage')
const CustomersPage = screen(() => import('./customers/CustomersPage'), 'CustomersPage')
const FleetPage = screen(() => import('./fleet/FleetPage'), 'FleetPage')
const NotificationsPage = screen(() => import('./notifications/NotificationsPage'), 'NotificationsPage')
const ResultsPage = screen(() => import('./analytics/ResultsPage'), 'ResultsPage')
const TeamPage = screen(() => import('./settings/TeamPage'), 'TeamPage')
const IntegrationsPage = screen(() => import('./integrations/IntegrationsPage'), 'IntegrationsPage')
const SettingsPage = screen(() => import('./settings/SettingsPage'), 'SettingsPage')

export function App() {
  return (
    <Routes>
      <Route path="/entrar" element={<LoginPage />} />
      <Route path="/restablecer" element={<PasswordResetPage />} />
      <Route path="/invitacion" element={<InvitationPage />} />
      <Route
        element={
          <SignedIn>
            <Layout />
          </SignedIn>
        }
      >
        <Route index element={<Navigate to="/inicio" replace />} />
        <Route path="inicio" element={<HomePage />} />
        <Route path="planes" element={<PlansPage />} />
        <Route path="planes/:id" element={<PlannerPage />} />
        <Route path="monitoreo" element={<MonitoringPage />} />
        <Route path="monitoreo/rutas/:id" element={<RoutePage />} />
        <Route path="mensajes" element={<MessagesPage />} />
        <Route path="pedidos" element={<OrdersPage />} />
        <Route path="preventa" element={<SalesPage />} />
        <Route path="clientes" element={<CustomersPage />} />
        <Route path="flota" element={<FleetPage />} />
        <Route path="avisos" element={<NotificationsPage />} />
        <Route path="resultados" element={<ResultsPage />} />
        <Route path="equipo" element={<TeamPage />} />
        <Route path="integraciones" element={<IntegrationsPage />} />
        <Route path="configuracion" element={<SettingsPage />} />
        <Route path="*" element={<Navigate to="/inicio" replace />} />
      </Route>
    </Routes>
  )
}

function SignedIn({ children }: { children: ReactNode }) {
  const state = useSessionState()
  const location = useLocation()
  if (state.status === 'loading') {
    return <Spinner fullscreen label={tr('Abriendo sesión…', 'Signing in…')} />
  }
  if (state.status === 'anonymous') {
    return <Navigate to="/entrar" replace state={{ from: location.pathname }} />
  }
  return children
}
