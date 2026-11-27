import { Archive, Send, Undo2 } from 'lucide-react'
import type { ScenarioSummary } from '../api/types'
import { ButtonSpinner, ErrorMessage, Modal } from '../components/ui'
import { timeOfDay } from '../lib/format'
import { tr } from '../lib/i18n'

export const ACTION_DONE = {
  solve: tr('Optimización en marcha', 'Optimization running'),
  stop: tr('Optimización detenida; se quedó el mejor plan', 'Optimization stopped; the best plan was kept'),
  publish: tr('Plan publicado: los choferes ya lo ven', 'Plan published: drivers can see it now'),
  unpublish: tr('Publicación retirada', 'Publication withdrawn'),
  archive: tr('Escenario archivado', 'Scenario archived'),
} as const

const CONFIRMATIONS = {
  publish: {
    icon: Send,
    tone: 'success',
    title: tr('Publicar el plan del día', 'Publish the day’s plan'),
    body: tr('Sus pedidos pasan a planificados y es el plan que verán los choferes.', 'Its orders become planned and it is the plan drivers will see.'),
    button: tr('Publicar', 'Publish'),
  },
  unpublish: {
    icon: Undo2,
    tone: 'warning',
    title: tr('Retirar la publicación', 'Withdraw the publication'),
    body: tr('Sus pedidos vuelven a pendientes y el escenario queda como borrador.', 'Its orders go back to pending and the scenario becomes a draft.'),
    button: tr('Retirar', 'Withdraw'),
  },
  archive: {
    icon: Archive,
    tone: 'danger',
    title: tr('Archivar el escenario', 'Archive the scenario'),
    body: tr('Deja de aparecer en la lista del día. Los pedidos no cambian.', 'It no longer shows in the day’s list. The orders do not change.'),
    button: tr('Archivar', 'Archive'),
  },
} as const

export function ConfirmDialog({
  kind,
  feasible,
  replaces,
  replacesInPart,
  blockedBy,
  pending,
  error,
  onCancel,
  onConfirm,
}: {
  kind: keyof typeof CONFIRMATIONS
  feasible: boolean
  /** The plans published for the same day that publishing replaces: the depot's, or all of them for every depot */
  replaces: ScenarioSummary[]
  /** A driver already started a route of the one it replaces: only its routes still in the depot are replaced */
  replacesInPart?: boolean
  /** The plan of all depots published that day, which a depot's plan cannot go over */
  blockedBy?: ScenarioSummary
  pending: boolean
  error: unknown
  onCancel: () => void
  onConfirm: () => void
}) {
  const text = CONFIRMATIONS[kind]
  return (
    <Modal title={text.title} icon={text.icon} tone={text.tone} onClose={onCancel}>
      <div className="stack">
        <p className="muted">{text.body}</p>
        {blockedBy && (
          <div className="alert alert-warning">
            {tr(
              `El día ya tiene publicado «${blockedBy.name}», un plan de todos los almacenes. Publica otro de todos los almacenes encima, o retíralo antes de planear almacén por almacén.`,
              `The day already has “${blockedBy.name}” published, a plan for all depots. Publish another one for all depots over it, or withdraw it before planning depot by depot.`,
            )}
          </div>
        )}
        {replaces.length > 1 && (
          <div className="alert alert-info">
            {tr(
              `Reemplaza los planes de cada almacén (${replaces.map((plan) => `«${plan.name}»`).join(', ')}): sus rutas que siguen en el patio se retiran y las que ya salieron siguen como van.`,
              `Replaces each depot’s plan (${replaces.map((plan) => `“${plan.name}”`).join(', ')}): their routes still in the yard are withdrawn and the ones already out carry on.`,
            )}
          </div>
        )}
        {replaces.length === 1 && (
          <div className="alert alert-info">
            {replacesInPart ? (
              tr(
                `Reemplaza las rutas de «${replaces[0].name}» que siguen en el patio; las que ya salieron siguen como van. Los choferes que no han arrancado reciben sus rutas nuevas.`,
                `Replaces the routes of “${replaces[0].name}” still in the yard; the ones already out carry on. Drivers who have not started get their new routes.`,
              )
            ) : (
              tr(
                `Reemplaza a «${replaces[0].name}», publicado a las ${timeOfDay(replaces[0].publishedAt)}: sus rutas se retiran y los choferes reciben las nuevas.`,
                `Replaces “${replaces[0].name}”, published at ${timeOfDay(replaces[0].publishedAt)}: its routes are withdrawn and drivers get the new ones.`,
              )
            )}
          </div>
        )}
        {kind === 'publish' && !feasible && (
          <div className="alert alert-warning">
            {tr(
              'Este plan rompe reglas duras; revisa la pestaña Reglas antes de publicarlo.',
              'This plan breaks hard rules; check the Rules tab before publishing it.',
            )}
          </div>
        )}
        <ErrorMessage error={error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onCancel}>
            {tr('Volver', 'Back')}
          </button>
          <button
            type="button"
            className={kind === 'archive' ? 'danger' : undefined}
            disabled={pending || Boolean(blockedBy)}
            onClick={onConfirm}
          >
            {pending && <ButtonSpinner />}
            {replaces.length > 0 ? tr('Publicar y reemplazar', 'Publish and replace') : text.button}
          </button>
        </div>
      </div>
    </Modal>
  )
}
