import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Camera, Coins, Package, PenLine, Save, ShieldCheck, SlidersHorizontal, Truck, Undo2, Wallet } from 'lucide-react'
import { useState } from 'react'
import { organization } from '../api/endpoints'
import type { OrganizationView } from '../api/types'
import { useToast } from '../components/toast'
import { ButtonSpinner, ErrorMessage, Field } from '../components/ui'
import { dimensionLabel, dimensionUnit } from '../lib/format'
import { tr } from '../lib/i18n'
import { SettingsSection, SwitchRow, UnitInput } from './SettingsControls'
import { ZONES, cents, pesos, zoneName } from './settingsFormat'

export function OperationForm({ organization: current, editable }: { organization: OrganizationView; editable: boolean }) {
  const queryClient = useQueryClient()
  const toast = useToast()
  const initial = {
    timeZone: current.timeZone,
    tolerance: String(current.windowToleranceMinutes),
    geofence: String(current.geofenceRadiusMeters),
    retention: String(current.locationRetentionDays),
    requirePhoto: current.requirePhoto,
    requireSignature: current.requireSignature,
    cashOnDelivery: current.cashOnDelivery,
    perKm: pesos(current.costPerKmCents),
    perHour: pesos(current.costPerHourCents),
    fixed: pesos(current.vehicleFixedCostCents),
  }
  const [form, setForm] = useState(initial)
  const set = <K extends keyof typeof initial>(key: K, value: (typeof initial)[K]) =>
    setForm((previous) => ({ ...previous, [key]: value }))
  const changes = (Object.keys(initial) as (keyof typeof initial)[]).filter((key) => form[key] !== initial[key]).length
  const save = useMutation({
    mutationFn: () =>
      organization.updateSettings({
        timeZone: form.timeZone,
        currency: current.currency,
        locale: current.locale,
        // Changing what loads are measured in would leave every vehicle and order without its numbers
        capacityDimensions: current.capacityDimensions,
        costPerKmCents: cents(form.perKm),
        costPerHourCents: cents(form.perHour),
        vehicleFixedCostCents: cents(form.fixed),
        geofenceRadiusMeters: Number(form.geofence),
        windowToleranceMinutes: Number(form.tolerance),
        requirePhoto: form.requirePhoto,
        requireSignature: form.requireSignature,
        cashOnDelivery: form.cashOnDelivery,
        locationRetentionDays: Number(form.retention),
      }),
    onSuccess: (saved) => {
      queryClient.setQueryData(['organization'], saved)
      toast.success(tr('Configuración guardada', 'Settings saved'))
    },
  })
  const zones = ZONES.includes(current.timeZone) ? ZONES : [current.timeZone, ...ZONES]
  return (
    <form
      className="settings-operation"
      onSubmit={(event) => {
        event.preventDefault()
        save.mutate()
      }}
    >
      <fieldset disabled={!editable}>
        <SettingsSection
          id="operacion"
          icon={SlidersHorizontal}
          title={tr('Operación', 'Operation')}
          description={tr('La hora que rige el día, cuánto retraso se tolera y qué tan cerca del cliente debe estar el camión al entregar.', 'The time that rules the day, how much delay is tolerated and how close to the customer the truck must be when delivering.')}
        >
          <div className="settings-fields">
            <Field label={tr('Zona horaria', 'Time zone')} hint={tr('Define qué es «hoy» y las horas de cada ventana.', 'Defines what “today” is and the hours of each window.')}>
              <select value={form.timeZone} onChange={(event) => set('timeZone', event.target.value)}>
                {zones.map((zone) => (
                  <option key={zone} value={zone}>
                    {zoneName(zone)}
                  </option>
                ))}
              </select>
            </Field>
            <Field label={tr('Tolerancia de ventana', 'Window tolerance')} hint={tr('Retraso que aún no cuenta como tarde (0 a 120).', 'Delay that still does not count as late (0 to 120).')}>
              <UnitInput min={0} max={120} suffix="min" value={form.tolerance} onChange={(next) => set('tolerance', next)} />
            </Field>
            <Field label={tr('Radio de entrega', 'Delivery radius')} hint={tr('Más lejos del cliente, la entrega levanta una alerta (50 a 2000).', 'Farther from the customer, the delivery raises an alert (50 to 2000).')}>
              <UnitInput min={50} max={2000} suffix="m" value={form.geofence} onChange={(next) => set('geofence', next)} />
            </Field>
            <Field label={tr('Historial de ubicaciones', 'Location history')} hint={tr('Después se borran (7 a 365).', 'Deleted afterwards (7 to 365).')}>
              <UnitInput min={7} max={365} suffix={tr('días', 'days')} value={form.retention} onChange={(next) => set('retention', next)} />
            </Field>
          </div>
        </SettingsSection>

        <SettingsSection
          id="entregas"
          icon={ShieldCheck}
          title={tr('Prueba de entrega', 'Proof of delivery')}
          description={tr('Lo que el chofer debe registrar en la app antes de cerrar cada entrega.', 'What the driver must record in the app before closing each delivery.')}
        >
          <div className="switch-list">
            <SwitchRow
              icon={Camera}
              title={tr('Foto de la entrega', 'Delivery photo')}
              description={tr('La mercancía en el lugar, como evidencia.', 'The goods on site, as evidence.')}
              checked={form.requirePhoto}
              onChange={(next) => set('requirePhoto', next)}
            />
            <SwitchRow
              icon={PenLine}
              title={tr('Firma de quien recibe', 'Recipient’s signature')}
              description={tr('Se firma en la pantalla del teléfono.', 'Signed on the phone screen.')}
              checked={form.requireSignature}
              onChange={(next) => set('requireSignature', next)}
            />
            <SwitchRow
              icon={Wallet}
              title={tr('Cobro contra entrega', 'Cash on delivery')}
              description={tr('El chofer anota lo cobrado y lo entrega al cerrar su ruta.', 'The driver records what was collected and hands it in when closing the route.')}
              checked={form.cashOnDelivery}
              onChange={(next) => set('cashOnDelivery', next)}
            />
          </div>
        </SettingsSection>

        <SettingsSection
          id="costos"
          icon={Coins}
          title={tr('Costos', 'Costs')}
          description={tr(
            `Lo que pesa el optimizador al elegir rutas, en ${current.currency}. Con costos reales, el plan ahorra lo que de verdad cuesta.`,
            `What the optimizer weighs when choosing routes, in ${current.currency}. With real costs, the plan saves what really costs.`,
          )}
        >
          <div className="settings-fields three">
            <Field label={tr('Por kilómetro', 'Per kilometer')}>
              <UnitInput min={0} step="0.01" prefix="$" value={form.perKm} onChange={(next) => set('perKm', next)} />
            </Field>
            <Field label={tr('Por hora de chofer', 'Per driver hour')}>
              <UnitInput min={0} step="0.01" prefix="$" value={form.perHour} onChange={(next) => set('perHour', next)} />
            </Field>
            <Field label={tr('Por vehículo que sale', 'Per vehicle going out')}>
              <UnitInput min={0} step="0.01" prefix="$" value={form.fixed} onChange={(next) => set('fixed', next)} />
            </Field>
          </div>
        </SettingsSection>
      </fieldset>

      <SettingsSection
        id="unidades"
        icon={Package}
        title={tr('Unidades de carga', 'Load units')}
        description={tr('En qué se mide lo que lleva cada camión. Se fija al crear la empresa, porque cambiarla alteraría los números de cada vehículo y pedido.', 'What each truck’s load is measured in. It is set when the company is created, because changing it would alter every vehicle’s and order’s numbers.')}
      >
        <ul className="settings-units">
          {current.capacityDimensions.map((dimension) => (
            <li key={dimension}>
              <Truck />
              <strong>{dimensionLabel(dimension)}</strong>
              <span className="mono">{dimensionUnit(dimension)}</span>
            </li>
          ))}
        </ul>
      </SettingsSection>

      {editable && changes > 0 && (
        <div className="save-bar settings-save-bar" role="status">
          <span>
            <strong>
              {tr(
                `${changes} ${changes === 1 ? 'cambio' : 'cambios'} sin guardar`,
                `${changes} unsaved ${changes === 1 ? 'change' : 'changes'}`,
              )}
            </strong>
            <small>{tr('en operación, entregas o costos', 'in operation, deliveries or costs')}</small>
          </span>
          <ErrorMessage error={save.error} />
          <div className="actions">
            <button type="button" className="secondary sm" disabled={save.isPending} onClick={() => setForm(initial)}>
              <Undo2 />
              {tr('Descartar', 'Discard')}
            </button>
            <button type="submit" className="sm" disabled={save.isPending}>
              {save.isPending ? <ButtonSpinner /> : <Save />}
              {tr('Guardar cambios', 'Save changes')}
            </button>
          </div>
        </div>
      )}
    </form>
  )
}
