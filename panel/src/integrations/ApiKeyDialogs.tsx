import { useMutation } from '@tanstack/react-query'
import { KeyRound, Trash2 } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { integrations } from '../api/endpoints'
import type { ApiKeyView, ApiScope } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field, Modal } from '../components/ui'
import { tr } from '../lib/i18n'
import { SCOPE_ORDER, SCOPES } from './integrations'
import { SecretShown } from './SecretShown'

export function CreateKeyDialog({ onClose, onCreated }: { onClose: () => void; onCreated: () => void }) {
  const [name, setName] = useState('')
  const [scopes, setScopes] = useState<ApiScope[]>(['orders:read', 'orders:write'])
  const create = useMutation({
    mutationFn: () => integrations.createApiKey(name.trim(), scopes),
    onSuccess: onCreated,
  })

  const submit = (event: FormEvent) => {
    event.preventDefault()
    if (name.trim() && scopes.length > 0) {
      create.mutate()
    }
  }

  return (
    <Modal
      title={create.data ? tr('Clave creada', 'Key created') : tr('Crear clave de API', 'Create API key')}
      icon={KeyRound}
      onClose={onClose}
    >
      {create.data ? (
        <SecretShown
          label={tr(`Clave «${create.data.apiKey.name}»`, `Key “${create.data.apiKey.name}”`)}
          value={create.data.key}
          note={tr(
            'Cópiala ahora en tu sistema: solo se muestra esta vez. Si la pierdes, revócala y crea otra.',
            'Copy it into your system now: it is shown only this once. If you lose it, revoke it and create another.',
          )}
          onClose={onClose}
        >
          <pre className="integrations-code">{`curl -H "X-Api-Key: ${create.data.key}" \\
  ${window.location.origin}/api/v1/orders`}</pre>
        </SecretShown>
      ) : (
        <form className="stack" onSubmit={submit}>
          <Field
            label={tr('Nombre', 'Name')}
            hint={tr(
              'El sistema que la usará: «Punto de venta sucursal centro», «Shopify»…',
              'The system that will use it: “Downtown branch point of sale”, “Shopify”…',
            )}
          >
            <input autoFocus required maxLength={60} value={name} onChange={(event) => setName(event.target.value)} />
          </Field>
          <fieldset className="checks event-checks">
            <legend>{tr('Qué puede hacer', 'What it can do')}</legend>
            {SCOPE_ORDER.map((scope) => (
              <label key={scope} className="check">
                <input
                  type="checkbox"
                  checked={scopes.includes(scope)}
                  onChange={(change) =>
                    setScopes(change.target.checked ? [...scopes, scope] : scopes.filter((value) => value !== scope))
                  }
                />
                <span>
                  {SCOPES[scope].label}
                  <small className="muted">{SCOPES[scope].hint}</small>
                </span>
              </label>
            ))}
          </fieldset>
          <ErrorMessage error={create.error} />
          <div className="actions">
            <button type="button" className="secondary" onClick={onClose}>
              {tr('Cancelar', 'Cancel')}
            </button>
            <button type="submit" disabled={create.isPending || !name.trim() || scopes.length === 0}>
              {create.isPending ? <ButtonSpinner /> : <KeyRound />}
              {tr('Crear clave', 'Create key')}
            </button>
          </div>
        </form>
      )}
    </Modal>
  )
}

export function RevokeKeyDialog({
  apiKey,
  onClose,
  onRevoked,
}: {
  apiKey: ApiKeyView
  onClose: () => void
  onRevoked: () => void
}) {
  const toast = useToast()
  const revoke = useMutation({
    mutationFn: () => integrations.revokeApiKey(apiKey.id),
    onSuccess: () => {
      toast.success(tr('Clave revocada', 'Key revoked'), tr(`${apiKey.name} ya no puede entrar.`, `${apiKey.name} can no longer get in.`))
      onRevoked()
    },
  })
  return (
    <Modal title={tr(`¿Revocar «${apiKey.name}»?`, `Revoke “${apiKey.name}”?`)} icon={KeyRound} tone="danger" onClose={onClose}>
      <div className="stack">
        <p>
          {tr(
            'Deja de funcionar al instante y no se puede reactivar: el sistema que la use recibirá 401 hasta que le pongas una clave nueva.',
            'It stops working at once and cannot be reactivated: the system using it will get 401 until you give it a new key.',
          )}
        </p>
        <ErrorMessage error={revoke.error} />
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="button" className="danger" disabled={revoke.isPending} onClick={() => revoke.mutate()}>
            {revoke.isPending ? <ButtonSpinner /> : <Trash2 />}
            {tr('Revocar', 'Revoke')}
          </button>
        </div>
      </div>
    </Modal>
  )
}
