import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Building2, MessageCircle, Phone, Save } from 'lucide-react'
import { useState } from 'react'
import { organization } from '../api/endpoints'
import type { OrganizationView } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field, Skeleton } from '../components/ui'
import { tr } from '../lib/i18n'
import { ReadOnlyValue, SettingsSection } from './SettingsControls'
import { createdOn } from './settingsFormat'

export function NameSection({ organization: current, editable }: { organization: OrganizationView; editable: boolean }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const [name, setName] = useState(current.name)
  const save = useMutation({
    mutationFn: () => organization.rename(name.trim()),
    onSuccess: (saved) => {
      queryClient.setQueryData<OrganizationView>(['organization'], (previous) =>
        previous ? { ...previous, name: saved.name } : previous,
      )
      void queryClient.invalidateQueries({ queryKey: ['me', 'organizations'] })
      setName(saved.name)
      toast.success(tr('Nombre guardado', 'Name saved'))
    },
  })
  const changed = name.trim() !== current.name
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault()
        save.mutate()
      }}
    >
      <SettingsSection
        id="general"
        icon={Building2}
        title="General"
        description={tr('El nombre que ven tu equipo, los choferes en su app y los clientes en su enlace de seguimiento.', 'The name your team, the drivers in their app and the customers on their tracking link see.')}
        footer={
          editable && (
            <>
              <span className="settings-footer-note">{changed ? tr('Cambio sin guardar', 'Unsaved change') : tr('Máximo 80 caracteres.', 'At most 80 characters.')}</span>
              <button type="submit" className="sm" disabled={save.isPending || !name.trim() || !changed}>
                {save.isPending ? <ButtonSpinner /> : <Save />}
                {tr('Guardar', 'Save')}
              </button>
            </>
          )
        }
      >
        <Field label={tr('Nombre de la empresa', 'Company name')}>
          <input value={name} maxLength={80} disabled={!editable} onChange={(event) => setName(event.target.value)} />
        </Field>
        <div className="settings-readonly-grid">
          <ReadOnlyValue label={tr('Moneda', 'Currency')} value={current.currency} />
          <ReadOnlyValue label={tr('Idioma y formato', 'Language and format')} value={current.locale} />
          <ReadOnlyValue label={tr('Alta', 'Created')} value={createdOn(current)} />
        </div>
        <ErrorMessage error={save.error} />
      </SettingsSection>
    </form>
  )
}

export function ContactSection({ editable }: { editable: boolean }) {
  const contact = useQuery({ queryKey: ['organization-contact'], queryFn: organization.contact })
  if (contact.isPending) {
    return (
      <SettingsSection id="contacto" icon={Phone} title={tr('Contacto', 'Contact')} description={tr('Cargando…', 'Loading…')}>
        <Skeleton height={36} />
      </SettingsSection>
    )
  }
  if (contact.isError) {
    return (
      <SettingsSection id="contacto" icon={Phone} title={tr('Contacto', 'Contact')} description={tr('No se pudo cargar.', 'Could not load.')}>
        <ErrorMessage error={contact.error} />
      </SettingsSection>
    )
  }
  return <ContactForm phone={contact.data.phone} editable={editable} />
}

/**
 * The one phone customers call or write to from their tracking page and drivers call from the app. Empty hides
 * those buttons; the preview shows what the customer gets.
 */
function ContactForm({ phone, editable }: { phone: string | null; editable: boolean }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const [value, setValue] = useState(phone ?? '')
  const save = useMutation({
    mutationFn: () => organization.changeContact(value.trim() || null),
    onSuccess: (saved) => {
      queryClient.setQueryData(['organization-contact'], saved)
      setValue(saved.phone ?? '')
      toast.success(saved.phone ? tr('Teléfono guardado', 'Phone saved') : tr('Teléfono quitado', 'Phone removed'))
    },
  })
  const changed = value.trim() !== (phone ?? '')
  const shown = value.trim()
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault()
        save.mutate()
      }}
    >
      <SettingsSection
        id="contacto"
        icon={Phone}
        title={tr('Contacto', 'Contact')}
        description={tr('El teléfono de la oficina. Los clientes llaman o escriben por WhatsApp desde su enlace de seguimiento, también cuando una entrega no se pudo hacer, y los choferes lo marcan desde la app.', 'The office phone. Customers call or write on WhatsApp from their tracking link, also when a delivery could not be made, and drivers dial it from the app.')}
        footer={
          editable && (
            <>
              <span className="settings-footer-note">
                {changed ? tr('Cambio sin guardar', 'Unsaved change') : tr('Vacío oculta los botones de llamar y WhatsApp.', 'Empty hides the call and WhatsApp buttons.')}
              </span>
              <button type="submit" className="sm" disabled={save.isPending || !changed}>
                {save.isPending ? <ButtonSpinner /> : <Save />}
                {tr('Guardar', 'Save')}
              </button>
            </>
          )
        }
      >
        <Field label={tr('Teléfono de la oficina', 'Office phone')} hint={tr('Con lada, p. ej. 55 1234 5678 o +52 55 1234 5678', 'With area code, e.g. 55 1234 5678 or +52 55 1234 5678')}>
          <input
            type="tel"
            inputMode="tel"
            value={value}
            maxLength={30}
            disabled={!editable}
            placeholder={tr('Sin teléfono', 'No phone')}
            onChange={(event) => setValue(event.target.value)}
          />
        </Field>
        <div className="settings-preview" aria-label={tr('Así lo ve tu cliente', 'How your customer sees it')}>
          <span className="settings-preview-label">{tr('Así lo ve tu cliente', 'How your customer sees it')}</span>
          {shown ? (
            <div className="settings-preview-actions">
              <span className="settings-preview-button">
                <Phone />
                {tr('Llamar', 'Call')}
              </span>
              <span className="settings-preview-button whatsapp">
                <MessageCircle />
                WhatsApp
              </span>
              <small>{shown}</small>
            </div>
          ) : (
            <small className="muted">
              {tr('Sin teléfono, el cliente no ve botones para comunicarse.', 'Without a phone, the customer sees no buttons to get in touch.')}
            </small>
          )}
        </div>
        <ErrorMessage error={save.error} />
      </SettingsSection>
    </form>
  )
}
