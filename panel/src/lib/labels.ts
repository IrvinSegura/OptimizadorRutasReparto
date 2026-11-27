import type {
  AlertKind,
  CustomerRequestKind,
  DayOfWeek,
  FuelType,
  NoticeChannel,
  NoticeKind,
  NoticeLanguage,
  NoticeStatus,
  OrderKind,
  OrderPriority,
  OrderStatus,
  Role,
  RouteStatus,
  ScenarioStatus,
  StopStatus,
  UnassignedReason,
  VehicleSkill,
  VehicleType,
  ViolationKind,
  WeightProfile,
} from '../api/types'
import type { Tone } from '../components/ui'
import { tr } from './i18n'

// What the panel calls each value of the API's enums

export const ROLES: Record<Role, string> = {
  OWNER: tr('Propietario', 'Owner'),
  ADMIN: tr('Administrador', 'Administrator'),
  DISPATCHER: tr('Despachador', 'Dispatcher'),
  VIEWER: tr('Consulta', 'Viewer'),
}

export const DAYS: Record<DayOfWeek, string> = {
  MONDAY: tr('Lunes', 'Monday'),
  TUESDAY: tr('Martes', 'Tuesday'),
  WEDNESDAY: tr('Miércoles', 'Wednesday'),
  THURSDAY: tr('Jueves', 'Thursday'),
  FRIDAY: tr('Viernes', 'Friday'),
  SATURDAY: tr('Sábado', 'Saturday'),
  SUNDAY: tr('Domingo', 'Sunday'),
}

export const DAY_ORDER = Object.keys(DAYS) as DayOfWeek[]

export const ORDER_STATUS: Record<OrderStatus, string> = {
  PENDING: tr('Pendiente', 'Pending'),
  PLANNED: tr('Planificado', 'Planned'),
  IN_TRANSIT: tr('En ruta', 'On the road'),
  DELIVERED: tr('Entregado', 'Delivered'),
  PARTIALLY_DELIVERED: tr('Entrega parcial', 'Partly delivered'),
  FAILED: tr('No entregado', 'Not delivered'),
  CANCELLED: tr('Cancelado', 'Cancelled'),
}

export const ORDER_TONE: Record<OrderStatus, Tone> = {
  PENDING: 'warning',
  PLANNED: 'info',
  IN_TRANSIT: 'info',
  DELIVERED: 'success',
  PARTIALLY_DELIVERED: 'warning',
  FAILED: 'danger',
  CANCELLED: 'neutral',
}

export const ORDER_KIND: Record<OrderKind, string> = {
  DELIVERY: tr('Entrega', 'Delivery'),
  PICKUP: tr('Recolección', 'Pickup'),
  DELIVERY_AND_RETURN: tr('Entrega y devolución', 'Delivery and return'),
}

export const PRIORITY: Record<OrderPriority, string> = {
  NORMAL: tr('Normal', 'Normal'),
  HIGH: tr('Alta', 'High'),
  MUST_DELIVER: tr('Obligatoria', 'Mandatory'),
}

export const SKILLS: Record<VehicleSkill, string> = {
  REFRIGERATED: tr('Refrigerado', 'Refrigerated'),
  LIFTGATE: tr('Rampa', 'Liftgate'),
  SMALL_ACCESS: tr('Acceso reducido', 'Small access'),
}

export const VEHICLE_TYPES: Record<VehicleType, string> = {
  MOTORCYCLE: tr('Motocicleta', 'Motorcycle'),
  VAN: tr('Camioneta', 'Van'),
  TRUCK_3_5T: tr('Camión 3.5 t', '3.5 t truck'),
  TRUCK_10T: tr('Camión 10 t', '10 t truck'),
}

export const FUEL_TYPES: Record<FuelType, { label: string; unit: string }> = {
  DIESEL: { label: tr('Diésel', 'Diesel'), unit: 'L/100 km' },
  GASOLINE: { label: tr('Gasolina', 'Gasoline'), unit: 'L/100 km' },
  LPG: { label: tr('Gas LP', 'LPG'), unit: 'L/100 km' },
  ELECTRIC: { label: tr('Eléctrico', 'Electric'), unit: 'kWh/100 km' },
}

/** What the backend assumes for a vehicle entered without its fuel or consumption (FleetModel.VehicleType). */
export const USUAL_FUEL: Record<VehicleType, { fuel: FuelType; per100Km: number }> = {
  MOTORCYCLE: { fuel: 'GASOLINE', per100Km: 3.5 },
  VAN: { fuel: 'GASOLINE', per100Km: 12 },
  TRUCK_3_5T: { fuel: 'DIESEL', per100Km: 16 },
  TRUCK_10T: { fuel: 'DIESEL', per100Km: 28 },
}

export const SCENARIO_STATUS: Record<ScenarioStatus, string> = {
  DRAFT: tr('Borrador', 'Draft'),
  SOLVING: tr('Optimizando', 'Optimizing'),
  PUBLISHED: tr('Publicado', 'Published'),
  REPLACED: tr('Reemplazado en parte', 'Partly replaced'),
  ARCHIVED: tr('Archivado', 'Archived'),
}

export const WEIGHT_PROFILES: Record<WeightProfile, { label: string; hint: string }> = {
  BALANCED: { label: tr('Equilibrado', 'Balanced'), hint: tr('Costo total: vehículos, kilómetros y horas.', 'Total cost: vehicles, kilometers and hours.') },
  FEWER_VEHICLES: { label: tr('Menos vehículos', 'Fewer vehicles'), hint: tr('Sacar los menos camiones posibles.', 'Send out as few trucks as possible.') },
  FEWER_KILOMETERS: { label: tr('Menos kilómetros', 'Fewer kilometers'), hint: tr('Recorrer la menor distancia.', 'Drive the shortest distance.') },
  STRICT_PUNCTUALITY: { label: tr('Puntualidad estricta', 'Strict punctuality'), hint: tr('Llegar dentro de cada ventana aunque cueste más.', 'Arrive within every window even if it costs more.') },
  EVEN_WORKDAYS: { label: tr('Jornadas parejas', 'Even workdays'), hint: tr('Repartir el trabajo para que nadie termine mucho después.', 'Share the work so nobody finishes much later.') },
  LOWER_EMISSIONS: { label: tr('Menos emisiones', 'Lower emissions'), hint: tr('Menos CO₂: rutas cortas y los kilómetros a los vehículos que menos contaminan.', 'Less CO₂: short routes, and the kilometers to the cleanest vehicles.') },
}

export const UNASSIGNED_REASONS: Record<UnassignedReason, string> = {
  LOCATION_NOT_CONFIRMED: tr('La ubicación no está confirmada en el mapa.', 'The location is not confirmed on the map.'),
  NO_VEHICLE_WITH_SKILLS: tr('Ningún vehículo que sale tiene lo que pide la parada.', 'No vehicle going out has what the stop needs.'),
  NO_VEHICLE_ALLOWED_IN_ZONE: tr('Está en una zona restringida todo el día para los vehículos que salen.', 'It is in a zone closed all day to the vehicles going out.'),
  LARGER_THAN_ANY_VEHICLE: tr('No cabe en ningún vehículo, ni vacío.', 'It does not fit in any vehicle, even empty.'),
  UNREACHABLE_IN_TIME: tr('Ningún vehículo llega antes de que cierre y vuelve a tiempo.', 'No vehicle gets there before it closes and back in time.'),
  VEHICLES_FULL: tr('Los vehículos que podrían llevarlo ya van llenos.', 'The vehicles that could take it are already full.'),
  VEHICLES_OUT_OF_TIME: tr('Los vehículos que podrían llevarlo se quedan sin tiempo.', 'The vehicles that could take it run out of time.'),
}

export const VIOLATIONS: Record<ViolationKind, string> = {
  OVER_CAPACITY: tr('Excede la capacidad', 'Over capacity'),
  LATE_ARRIVAL: tr('Llega tarde', 'Arrives late'),
  PAST_SHIFT_END: tr('Vuelve después del turno', 'Back after the shift ends'),
  WORKDAY_TOO_LONG: tr('Jornada demasiado larga', 'Workday too long'),
  MISSING_SKILLS: tr('Vehículo sin lo que pide la parada', 'Vehicle lacks what the stop needs'),
  MUST_DELIVER_LEFT_OUT: tr('Pedido obligatorio fuera del plan', 'Mandatory order left out'),
  RESTRICTED_ZONE: tr('Entra a una zona restringida', 'Enters a restricted zone'),
}

export const GEOCODE_STATUS: Record<string, string> = {
  CONFIRMED: tr('Confirmada', 'Confirmed'),
  NEEDS_REVIEW: tr('Por revisar', 'To review'),
}

/** Who may do what, as the API checks it. */
export function canPlan(role: Role | undefined): boolean {
  return role === 'OWNER' || role === 'ADMIN' || role === 'DISPATCHER'
}

export function canAdminister(role: Role | undefined): boolean {
  return role === 'OWNER' || role === 'ADMIN'
}

/** Orders the API moves to another day: those not yet planned and those that could not be delivered. */
export function canRescheduleOrder(status: OrderStatus): boolean {
  return status === 'PENDING' || status === 'FAILED'
}

/** Orders the API cancels: those not yet on the street. */
export function canCancelOrder(status: OrderStatus): boolean {
  return status === 'PENDING' || status === 'PLANNED'
}

export const ROUTE_STATUS: Record<RouteStatus, string> = {
  ASSIGNED: tr('Por salir', 'Not started'),
  STARTED: tr('En ruta', 'On the road'),
  COMPLETED: tr('Terminada', 'Finished'),
}

export const ROUTE_TONE: Record<RouteStatus, Tone> = {
  ASSIGNED: 'neutral',
  STARTED: 'info',
  COMPLETED: 'success',
}

export const STOP_STATUS: Record<StopStatus, string> = {
  PENDING: tr('Pendiente', 'Pending'),
  ARRIVED: tr('En el cliente', 'At the customer'),
  DELIVERED: tr('Entregada', 'Delivered'),
  PARTIALLY_DELIVERED: tr('Parcial', 'Partial'),
  FAILED: tr('No entregada', 'Not delivered'),
  SKIPPED: tr('Pospuesta', 'Put off'),
  CANCELLED: tr('Cancelada', 'Cancelled'),
}

export const STOP_TONE: Record<StopStatus, Tone> = {
  PENDING: 'neutral',
  ARRIVED: 'info',
  DELIVERED: 'success',
  PARTIALLY_DELIVERED: 'warning',
  FAILED: 'danger',
  SKIPPED: 'warning',
  CANCELLED: 'neutral',
}

export const FAILURE_REASONS: Record<string, string> = {
  CUSTOMER_CLOSED: tr('Cerrado', 'Closed'),
  CUSTOMER_ABSENT: tr('No había quien recibiera', 'Nobody to receive it'),
  ORDER_REJECTED: tr('Rechazó el pedido', 'Order rejected'),
  NO_PAYMENT: tr('No pagó', 'Did not pay'),
  WRONG_ADDRESS: tr('Dirección incorrecta', 'Wrong address'),
  NO_ACCESS: tr('Sin acceso', 'No access'),
  OUT_OF_TIME: tr('Fuera de horario', 'Outside hours'),
  VEHICLE_PROBLEM: tr('Problema con el camión', 'Truck problem'),
  OTHER: tr('Otro', 'Other'),
}

export const INCIDENT_KINDS: Record<string, string> = {
  VEHICLE_BREAKDOWN: tr('Falla del camión', 'Truck breakdown'),
  ACCIDENT: tr('Accidente', 'Accident'),
  TRAFFIC: tr('Tráfico o bloqueo', 'Traffic or roadblock'),
  CUSTOMER_CLOSED: tr('Cliente cerrado', 'Customer closed'),
  OTHER: tr('Otro', 'Other'),
}

export const PAYMENT_METHODS: Record<string, string> = {
  CASH: tr('Efectivo', 'Cash'),
  TRANSFER: tr('Transferencia', 'Transfer'),
  CARD: tr('Tarjeta', 'Card'),
  CREDIT: tr('Crédito', 'Credit'),
}

export const NOTICE_KIND: Record<NoticeKind, { label: string; hint: string }> = {
  ROUTE_STARTED: { label: tr('Ruta en camino', 'Route on its way'), hint: tr('Al salir la ruta, a cada cliente con el rango de hora estimado', 'When the route leaves, to each customer with the estimated time range') },
  NEXT_STOP: { label: tr('Eres el siguiente', 'You are next'), hint: tr('Cuando el camión va hacia ese cliente; el enlace muestra el camión', 'When the truck heads to that customer; the link shows the truck') },
  DELIVERED: { label: tr('Entregado', 'Delivered'), hint: tr('Al cerrar la entrega, con la invitación a calificarla', 'When the delivery closes, with the invitation to rate it') },
  FAILED: { label: tr('No entregado', 'Not delivered'), hint: tr('Cuando no se pudo entregar, con el motivo', 'When it could not be delivered, with the reason') },
  OFFICE_REPLY: {
    label: tr('Respuesta de la oficina', 'Office reply'),
    hint: tr('Cuando respondes lo que el cliente avisó o reportó desde su enlace, con tu {respuesta}', 'When you answer what the customer said or reported from their link, with your {respuesta}'),
  },
  ETA_CHANGED: {
    label: tr('Cambió la hora', 'Time changed'),
    hint: tr('Cuando la hora estimada se mueve 20 min o más de la que se le dio; una vez por entrega', 'When the estimate moves 20 min or more from the one given; once per delivery'),
  },
  DISPATCH_ALERT: {
    label: tr('Alerta al despachador', 'Dispatcher alert'),
    hint: tr('Cada alerta nueva de Monitoreo, al WhatsApp o correo de alertas, con su {alerta}', 'Every new Monitoring alert, to the alerts WhatsApp or email, with its {alerta}'),
  },
  SUGGESTED_ORDER: {
    label: tr('Pedido sugerido', 'Suggested order'),
    hint: tr(
      'El día anterior, a las tiendas que el pronóstico espera (Preventa → Autopedido), con sus {cantidades}, la {hora} límite y el enlace de la tienda',
      'The day before, to the stores the forecast expects (Pre-sales → Auto-orders), with their {cantidades}, the {hora} deadline and the store link',
    ),
  },
}

export const NOTICE_LANGUAGE: Record<NoticeLanguage, string> = {
  es: tr('Español', 'Spanish'),
  en: tr('Inglés', 'English'),
}

/** The vehicle check the driver does before leaving. */
export const CHECK_ITEMS: Record<string, string> = {
  TIRES: tr('llantas', 'tires'),
  LIGHTS: tr('luces', 'lights'),
  BRAKES: tr('frenos', 'brakes'),
  FLUIDS: tr('aceite y líquidos', 'oil and fluids'),
  FUEL: tr('combustible', 'fuel'),
  DOCUMENTS: tr('documentos', 'documents'),
  CARGO_AREA: tr('caja de carga', 'cargo box'),
}

export const NOTICE_STATUS: Record<NoticeStatus, string> = {
  QUEUED: tr('En cola', 'Queued'),
  SENT: tr('Enviado', 'Sent'),
  DELIVERED: tr('Recibido', 'Delivered'),
  READ: tr('Leído', 'Read'),
  FAILED: tr('Falló', 'Failed'),
  SKIPPED: tr('No se envió', 'Not sent'),
}

export const NOTICE_TONE: Record<NoticeStatus, Tone> = {
  QUEUED: 'neutral',
  SENT: 'info',
  DELIVERED: 'success',
  READ: 'success',
  FAILED: 'danger',
  SKIPPED: 'neutral',
}

export const NOTICE_CHANNEL: Record<NoticeChannel, string> = {
  WHATSAPP: 'WhatsApp',
  EMAIL: tr('Correo', 'Email'),
}

export const ALERT_KIND: Record<AlertKind, string> = {
  RUNNING_LATE: tr('Va tarde', 'Running late'),
  OFF_ROUTE: tr('Fuera de ruta', 'Off route'),
  OUTSIDE_GEOFENCE: tr('Entrega lejos del cliente', 'Delivered away from the customer'),
  STOP_FAILED: tr('No se entregó', 'Not delivered'),
  CUSTOMER_REQUEST: tr('Aviso del cliente', 'Customer message'),
  VEHICLE_CHECK: tr('Revisión del vehículo', 'Vehicle check'),
}

export const CUSTOMER_REQUEST: Record<CustomerRequestKind, string> = {
  NOT_AVAILABLE: tr('no habrá quien reciba', 'nobody will be there to receive'),
  RESCHEDULE: tr('pide otro día', 'asks for another day'),
  INSTRUCTIONS: tr('dejó indicaciones', 'left instructions'),
  PROBLEM: tr('reporta un problema', 'reports a problem'),
}

export const ALERT_TONE: Record<AlertKind, Tone> = {
  RUNNING_LATE: 'warning',
  OFF_ROUTE: 'warning',
  OUTSIDE_GEOFENCE: 'warning',
  STOP_FAILED: 'danger',
  CUSTOMER_REQUEST: 'info',
  VEHICLE_CHECK: 'danger',
}
