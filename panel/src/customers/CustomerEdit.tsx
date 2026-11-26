import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { MapPin, Pencil } from 'lucide-react'
import { useState, type FormEvent } from 'react'
import { customers, fleet, type LocationRequest } from '../api/endpoints'
import type { CustomerView, DayOfWeek, NoticeLanguage, LocationView, TimeWindow, VehicleSkill } from '../api/types'
import { ArchiveButton } from '../components/ArchiveButton'
import { LocationPicker } from '../components/LocationPicker'
import { TimeInput } from '../components/pickers'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field, Modal } from '../components/ui'
import { receivingHours, shortTime } from '../lib/format'
import { DAY_ORDER, NOTICE_LANGUAGE, SKILLS } from '../lib/labels'
import './customers.css'
import { tr } from '../lib/i18n'

const blank = (value: string) => value.trim() || null

/** The customer was changed: whatever shows it reads it again. */
function useRefreshCustomer(customerId: string) {
  const queryClient = useQueryClient()
  return () => {
    void queryClient.invalidateQueries({ queryKey: ['customer', customerId] })
    void queryClient.invalidateQueries({ queryKey: ['customers'] })
    void queryClient.invalidateQueries({ queryKey: ['review'] })
  }
}

export function EditCustomerDialog({
  customer,
  onClose,
  onArchived,
}: {
  customer: CustomerView
  onClose: () => void
  onArchived: () => void
}) {
  const toast = useToast()
  const refresh = useRefreshCustomer(customer.id)
  const [code, setCode] = useState(customer.code)
  const [name, setName] = useState(customer.name)
  const [contactName, setContactName] = useState(customer.contactName ?? '')
  const [phone, setPhone] = useState(customer.phone ?? '')
  const [email, setEmail] = useState(customer.email ?? '')
  const [language, setLanguage] = useState<NoticeLanguage>(customer.language ?? 'es')
  const save = useMutation({
    mutationFn: () =>
      customers.update(customer.id, {
        code: code.trim(),
        name: name.trim(),
        contactName: blank(contactName),
        phone: blank(phone),
        email: blank(email),
        language,
      }),
    onSuccess: () => {
      refresh()
      toast.success(tr('Cliente guardado', 'Customer saved'))
      onClose()
    },
  })
  const submit = (event: FormEvent) => {
    event.preventDefault()
    save.mutate()
  }
  return (
    <Modal
      title={tr(`Editar ${customer.name}`, `Edit ${customer.name}`)}
      description={tr(
        'Sus datos de contacto; las direcciones se editan una por una.',
        'Its contact details; addresses are edited one by one.',
      )}
      icon={Pencil}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={submit}>
        <Field label={tr('Código', 'Code')}>
          <input required maxLength={40} value={code} onChange={(event) => setCode(event.target.value)} />
        </Field>
        <Field label={tr('Nombre', 'Name')}>
          <input required maxLength={120} value={name} onChange={(event) => setName(event.target.value)} />
        </Field>
        <Field label={tr('Encargado', 'Contact person')}>
          <input maxLength={120} value={contactName} onChange={(event) => setContactName(event.target.value)} />
        </Field>
        <Field label={tr('Teléfono', 'Phone')} hint={tr('Recibe los avisos por WhatsApp.', 'Gets the notices by WhatsApp.')}>
          <input type="tel" maxLength={25} value={phone} onChange={(event) => setPhone(event.target.value)} />
        </Field>
        <Field label={tr('Correo', 'Email')} hint={tr('Recibe los avisos por correo.', 'Gets the notices by email.')}>
          <input type="email" maxLength={254} value={email} onChange={(event) => setEmail(event.target.value)} />
        </Field>
        <Field label={tr('Idioma de los avisos', 'Language of the notices')}>
          <select value={language} onChange={(event) => setLanguage(event.target.value as NoticeLanguage)}>
            {(Object.keys(NOTICE_LANGUAGE) as NoticeLanguage[]).map((option) => (
              <option key={option} value={option}>
                {NOTICE_LANGUAGE[option]}
              </option>
            ))}
          </select>
        </Field>
        <div className="span-all">
          <ErrorMessage error={save.error} />
        </div>
        <div className="actions span-all">
          <ArchiveButton
            what={tr('cliente', 'customer')}
            run={() => customers.archive(customer.id)}
            onDone={() => {
              refresh()
              onArchived()
            }}
          />
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={save.isPending || !code.trim() || !name.trim()}>
            {save.isPending && <ButtonSpinner />}
            {tr('Guardar cliente', 'Save customer')}
          </button>
        </div>
      </form>
    </Modal>
  )
}

/** One window every day it opens: what the simple form can show and change. */
function uniformWindow(windows: LocationView['windows']): TimeWindow | null {
  const lists = DAY_ORDER.map((day) => windows[day] ?? [])
  const first = lists.find((list) => list.length > 0)
  if (!first) {
    return null
  }
  const same = lists.every(
    (list) => list.length === 0 || (list.length === 1 && list[0].opens === first[0].opens && list[0].closes === first[0].closes),
  )
  return same && first.length === 1 ? first[0] : null
}

/**
 * Adds a location to a customer, or changes one: address, point on the map, hours, service time and what the truck
 * needs. Hours the simple form cannot show (several windows a day, different days) stay as they are unless new ones
 * are written.
 */
export function LocationDialog({
  customerId,
  location,
  canArchive,
  onClose,
}: {
  customerId: string
  location?: LocationView
  /** A customer keeps at least one location */
  canArchive: boolean
  onClose: () => void
}) {
  const toast = useToast()
  const refresh = useRefreshCustomer(customerId)
  const uniform = location ? uniformWindow(location.windows) : null
  const [label, setLabel] = useState(location?.label ?? '')
  const [addressLine, setAddressLine] = useState(location?.addressLine ?? '')
  const [neighborhood, setNeighborhood] = useState(location?.neighborhood ?? '')
  const [postalCode, setPostalCode] = useState(location?.postalCode ?? '')
  const [city, setCity] = useState(location?.city ?? '')
  const [state, setState] = useState(location?.state ?? '')
  const [point, setPoint] = useState(
    location && location.latitude !== null && location.longitude !== null
      ? { latitude: location.latitude, longitude: location.longitude }
      : null,
  )
  const [serviceMinutes, setServiceMinutes] = useState(String(location?.serviceMinutes ?? 10))
  const [accessNotes, setAccessNotes] = useState(location?.accessNotes ?? '')
  const [skills, setSkills] = useState<VehicleSkill[]>(location?.requiredSkills ?? [])
  const [opens, setOpens] = useState(shortTime(uniform?.opens) || '')
  const [closes, setCloses] = useState(shortTime(uniform?.closes) || '')
  const [hoursTouched, setHoursTouched] = useState(false)
  const [preferredDriverId, setPreferredDriverId] = useState(location?.preferredDriverId ?? '')
  const [preferredOpens, setPreferredOpens] = useState(shortTime(location?.preferredWindow?.opens) || '')
  const [preferredCloses, setPreferredCloses] = useState(shortTime(location?.preferredWindow?.closes) || '')
  const drivers = useQuery({ queryKey: ['drivers'], queryFn: fleet.drivers, staleTime: 60_000 })
  const halfPreferred = !!preferredOpens !== !!preferredCloses
  const keepsComplexHours = !!location && !uniform && receivingHours(location.windows).length > 0 && !hoursTouched

  const windows = (): Partial<Record<DayOfWeek, TimeWindow[]>> => {
    if (location && !hoursTouched) {
      return location.windows
    }
    return opens && closes ? Object.fromEntries(DAY_ORDER.map((day) => [day, [{ opens, closes }]])) : {}
  }
  const save = useMutation({
    mutationFn: () => {
      const body: LocationRequest = {
        label: blank(label),
        addressLine: addressLine.trim(),
        neighborhood: blank(neighborhood),
        postalCode: blank(postalCode),
        city: blank(city),
        state: blank(state),
        latitude: point?.latitude ?? null,
        longitude: point?.longitude ?? null,
        serviceMinutes: Number(serviceMinutes) || null,
        accessNotes: blank(accessNotes),
        requiredSkills: skills,
        windows: windows(),
        preferredDriverId: preferredDriverId || null,
        preferredWindow: preferredOpens && preferredCloses ? { opens: preferredOpens, closes: preferredCloses } : null,
      }
      return location
        ? customers.updateLocation(customerId, location.id, body)
        : customers.addLocation(customerId, body)
    },
    onSuccess: () => {
      refresh()
      toast.success(location ? tr('Dirección guardada', 'Address saved') : tr('Dirección agregada', 'Address added'))
      onClose()
    },
  })
  const submit = (event: FormEvent) => {
    event.preventDefault()
    save.mutate()
  }
  const hoursChanged = (set: (value: string) => void) => (value: string) => {
    set(value)
    setHoursTouched(true)
  }
  return (
    <Modal
      title={location ? tr('Editar dirección', 'Edit address') : tr('Nueva dirección', 'New address')}
      description={tr(
        'Mueve el punto en el mapa si no cae justo en la entrada; sin punto, se busca la dirección.',
        'Move the point on the map if it does not fall right at the entrance; without a point, the address is looked up.',
      )}
      icon={MapPin}
      onClose={onClose}
      wide
    >
      <form className="form-grid" onSubmit={submit}>
        <Field label={tr('Nombre de la sucursal', 'Branch name')} hint={tr('Opcional, p. ej. «Bodega norte».', 'Optional, e.g. “North warehouse”.')}>
          <input maxLength={60} value={label} onChange={(event) => setLabel(event.target.value)} />
        </Field>
        <Field label={tr('Calle y número', 'Street and number')}>
          <input required maxLength={200} value={addressLine} onChange={(event) => setAddressLine(event.target.value)} />
        </Field>
        <Field label={tr('Colonia', 'Neighborhood')}>
          <input maxLength={120} value={neighborhood} onChange={(event) => setNeighborhood(event.target.value)} />
        </Field>
        <Field label={tr('Código postal', 'Postal code')}>
          <input inputMode="numeric" maxLength={10} value={postalCode} onChange={(event) => setPostalCode(event.target.value)} />
        </Field>
        <Field label={tr('Ciudad', 'City')}>
          <input maxLength={120} value={city} onChange={(event) => setCity(event.target.value)} />
        </Field>
        <Field label={tr('Estado', 'State')}>
          <input maxLength={80} value={state} onChange={(event) => setState(event.target.value)} />
        </Field>
        <div className="span-all">
          <LocationPicker value={point} address={addressLine} height={240} onChange={(next) => setPoint(next)} />
        </div>
        <Field label={tr('Minutos de servicio', 'Service minutes')}>
          <input type="number" min={1} max={240} value={serviceMinutes} onChange={(event) => setServiceMinutes(event.target.value)} />
        </Field>
        <Field
          label={tr('Recibe de', 'Receives from')}
          hint={
            keepsComplexHours
              ? tr(
                  `Ahora: ${receivingHours(location!.windows).join('; ')}. Escribe horas nuevas para dejar el mismo horario todos los días.`,
                  `Now: ${receivingHours(location!.windows).join('; ')}. Enter new hours to set the same hours every day.`,
                )
              : tr('Todos los días; vacío: a cualquier hora.', 'Every day; empty: any time.')
          }
        >
          <TimeInput value={opens} onChange={hoursChanged(setOpens)} placeholder={tr('A cualquier hora', 'Any time')} />
        </Field>
        <Field label={tr('Recibe hasta', 'Receives until')}>
          <TimeInput value={closes} onChange={hoursChanged(setCloses)} placeholder={tr('A cualquier hora', 'Any time')} />
        </Field>
        <fieldset className="span-all preference-group">
          <legend>{tr('Preferencias', 'Preferences')}</legend>
          <p className="muted">
            {tr(
              'El optimizador intenta cumplirlas, pero puede romperlas si no hay otra forma de entregar.',
              'The optimizer tries to keep them, but may break them if there is no other way to deliver.',
            )}
          </p>
          <div className="preference-fields">
            <Field
              label={tr('Chofer preferido', 'Preferred driver')}
              hint={tr('Solo cuenta los días que ese chofer trabaja.', 'Only counts on the days that driver works.')}
            >
              <select value={preferredDriverId} onChange={(event) => setPreferredDriverId(event.target.value)}>
                <option value="">{tr('Cualquiera', 'Any')}</option>
                {(drivers.data ?? []).map((driver) => (
                  <option key={driver.id} value={driver.id}>
                    {driver.fullName}
                  </option>
                ))}
                {preferredDriverId && drivers.data && !drivers.data.some((driver) => driver.id === preferredDriverId) && (
                  <option value={preferredDriverId}>{tr('Chofer archivado', 'Archived driver')}</option>
                )}
              </select>
            </Field>
            <Field
              label={tr('Prefiere recibir de', 'Prefers to receive from')}
              hint={tr('Dentro de su horario; vacío: sin preferencia.', 'Within its hours; empty: no preference.')}
            >
              <TimeInput value={preferredOpens} onChange={setPreferredOpens} placeholder={tr('Sin preferencia', 'No preference')} />
            </Field>
            <Field
              label={tr('Prefiere recibir hasta', 'Prefers to receive until')}
              error={halfPreferred ? tr('Escribe las dos horas o ninguna.', 'Enter both times or neither.') : undefined}
            >
              <TimeInput value={preferredCloses} onChange={setPreferredCloses} placeholder={tr('Sin preferencia', 'No preference')} />
            </Field>
          </div>
        </fieldset>
        <Field label={tr('Indicaciones para el chofer', 'Directions for the driver')} className="span-all">
          <input maxLength={500} value={accessNotes} onChange={(event) => setAccessNotes(event.target.value)} />
        </Field>
        <fieldset className="span-all checks">
          <legend>{tr('El camión necesita', 'The truck needs')}</legend>
          {(Object.entries(SKILLS) as [VehicleSkill, string][]).map(([value, text]) => (
            <label key={value} className="check">
              <input
                type="checkbox"
                checked={skills.includes(value)}
                onChange={(event) =>
                  setSkills(event.target.checked ? [...skills, value] : skills.filter((skill) => skill !== value))
                }
              />
              {text}
            </label>
          ))}
        </fieldset>
        <div className="span-all">
          <ErrorMessage error={save.error} />
        </div>
        <div className="actions span-all">
          {location && canArchive && (
            <ArchiveButton
              what={tr('dirección', 'address')}
              doneTitle={tr('Dirección archivada', 'Address archived')}
              run={() => customers.archiveLocation(customerId, location.id)}
              onDone={() => {
                refresh()
                onClose()
              }}
            />
          )}
          <button type="button" className="secondary" onClick={onClose}>
            {tr('Cancelar', 'Cancel')}
          </button>
          <button type="submit" disabled={save.isPending || !addressLine.trim() || halfPreferred}>
            {save.isPending && <ButtonSpinner />}
            {tr('Guardar dirección', 'Save address')}
          </button>
        </div>
      </form>
    </Modal>
  )
}
