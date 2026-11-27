import { useQuery, useQueryClient } from '@tanstack/react-query'
import { KeyRound, Plus, Trash2 } from 'lucide-react'
import { useState } from 'react'
import { integrations } from '../api/endpoints'
import type { ApiKeyView } from '../api/types'
import { Badge, EmptyState, ErrorMessage, Spinner } from '../components/ui'
import { dateTime } from '../lib/format'
import { tr } from '../lib/i18n'
import { CreateKeyDialog, RevokeKeyDialog } from './ApiKeyDialogs'
import { SCOPES } from './integrations'

export function ApiKeys() {
  const queryClient = useQueryClient()
  const keys = useQuery({
    queryKey: ['integrations', 'api-keys'],
    queryFn: integrations.apiKeys,
  })
  const [creating, setCreating] = useState(false)
  const [revoking, setRevoking] = useState<ApiKeyView | null>(null)
  const refresh = () => queryClient.invalidateQueries({ queryKey: ['integrations', 'api-keys'] })

  return (
    <div className="stack">
      <div className="integrations-toolbar">
        <p className="muted">
          {tr('Tu sistema manda la clave en el encabezado', 'Your system sends the key in the')} <code>X-Api-Key</code>
          {tr('. Cada clave solo hace lo que le permitas.', ' header. Each key only does what you allow it.')}
        </p>
        <button type="button" onClick={() => setCreating(true)}>
          <Plus />
          {tr('Crear clave', 'Create key')}
        </button>
      </div>
      <ErrorMessage error={keys.error} />
      {keys.isPending ? (
        <Spinner />
      ) : (keys.data ?? []).length === 0 ? (
        <EmptyState icon={KeyRound} title={tr('Sin claves todavía', 'No keys yet')}>
          {tr(
            'Crea una por cada sistema que se conecte, para poder revocarla sin afectar a los demás.',
            'Create one for each system that connects, so you can revoke it without affecting the others.',
          )}
        </EmptyState>
      ) : (
        <div className="table-card">
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">{tr('Nombre', 'Name')}</th>
                  <th scope="col">{tr('Permisos', 'Permissions')}</th>
                  <th scope="col">{tr('Último uso', 'Last used')}</th>
                  <th scope="col">{tr('Estado', 'Status')}</th>
                  <th scope="col">
                    <span className="sr-only">{tr('Acciones', 'Actions')}</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {(keys.data ?? []).map((key) => (
                  <tr key={key.id} className={key.revokedAt ? 'muted' : undefined}>
                    <td>
                      <span className="cell-stack">
                        <strong className="clip">{key.name}</strong>
                        <span className="cell-sub mono">{key.prefix}…</span>
                      </span>
                    </td>
                    <td>
                      <span className="webhook-events">
                        {key.scopes.map((scope) => (
                          <Badge key={scope} plain title={SCOPES[scope].hint}>
                            {SCOPES[scope].label}
                          </Badge>
                        ))}
                      </span>
                    </td>
                    <td>{key.lastUsedAt ? dateTime(key.lastUsedAt) : <span className="muted">{tr('Nunca', 'Never')}</span>}</td>
                    <td>
                      {key.revokedAt ? (
                        <Badge title={tr(`Revocada el ${dateTime(key.revokedAt)}`, `Revoked on ${dateTime(key.revokedAt)}`)}>
                          {tr('Revocada', 'Revoked')}
                        </Badge>
                      ) : (
                        <Badge tone="success" title={tr(`Creada el ${dateTime(key.createdAt)}`, `Created on ${dateTime(key.createdAt)}`)}>
                          {tr('Activa', 'Active')}
                        </Badge>
                      )}
                    </td>
                    <td className="num">
                      {!key.revokedAt && (
                        <button type="button" className="secondary sm danger" onClick={() => setRevoking(key)}>
                          <Trash2 />
                          {tr('Revocar', 'Revoke')}
                        </button>
                      )}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
      {creating && <CreateKeyDialog onClose={() => setCreating(false)} onCreated={() => void refresh()} />}
      {revoking && (
        <RevokeKeyDialog
          apiKey={revoking}
          onClose={() => setRevoking(null)}
          onRevoked={() => {
            setRevoking(null)
            void refresh()
          }}
        />
      )}
    </div>
  )
}
