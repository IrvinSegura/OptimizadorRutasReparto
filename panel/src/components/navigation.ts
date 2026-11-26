import {
  Activity,
  ChartColumn,
  ClipboardList,
  Handshake,
  Inbox,
  LayoutDashboard,
  MapPinned,
  MessageSquareText,
  Plug,
  Settings,
  Store,
  Truck,
  Users,
  Waypoints,
  type LucideIcon,
} from 'lucide-react'
import { tr } from '../lib/i18n'

export interface Section {
  to: string
  label: string
  description: string
  icon: LucideIcon
  /** The sidebar heading it goes under, in the panel's language */
  group: string
  /** Only owners and administrators see it */
  adminOnly?: boolean
}

/** Every screen of the panel, in the order the sidebar and the command palette list them. */
export const SECTIONS: Section[] = [
  {
    to: '/inicio',
    label: tr('Inicio', 'Home'),
    description: tr('Resumen del día', 'The day at a glance'),
    icon: LayoutDashboard,
    group: tr('Operación', 'Operations'),
  },
  {
    to: '/planes',
    label: tr('Planificación', 'Planning'),
    description: tr('Escenarios y optimización', 'Scenarios and optimization'),
    icon: Waypoints,
    group: tr('Operación', 'Operations'),
  },
  {
    to: '/monitoreo',
    label: tr('Monitoreo', 'Monitoring'),
    description: tr('Camiones en vivo', 'Trucks live'),
    icon: Activity,
    group: tr('Operación', 'Operations'),
  },
  {
    to: '/mensajes',
    label: tr('Mensajes', 'Messages'),
    description: tr('Choferes y tiendas', 'Drivers and stores'),
    icon: Inbox,
    group: tr('Operación', 'Operations'),
  },
  {
    to: '/pedidos',
    label: tr('Pedidos', 'Orders'),
    description: tr('Captura e importación', 'Entry and import'),
    icon: ClipboardList,
    group: tr('Operación', 'Operations'),
  },
  {
    to: '/preventa',
    label: tr('Preventa', 'Pre-sales'),
    description: tr('Vendedores, territorio y visitas', 'Sales reps, territory and visits'),
    icon: Handshake,
    group: tr('Operación', 'Operations'),
  },
  {
    to: '/clientes',
    label: tr('Clientes', 'Customers'),
    description: tr('Tiendas y ubicaciones', 'Stores and locations'),
    icon: Store,
    group: tr('Catálogos', 'Catalogs'),
  },
  {
    to: '/flota',
    label: tr('Flota', 'Fleet'),
    description: tr('Vehículos, choferes y almacenes', 'Vehicles, drivers and depots'),
    icon: Truck,
    group: tr('Catálogos', 'Catalogs'),
  },
  {
    to: '/avisos',
    label: tr('Avisos', 'Notices'),
    description: tr('WhatsApp, correo y calificaciones', 'WhatsApp, email and ratings'),
    icon: MessageSquareText,
    group: tr('Clientes', 'Customers'),
  },
  {
    to: '/resultados',
    label: tr('Resultados', 'Results'),
    description: tr('Puntualidad, fallos, km y costo por periodo', 'Punctuality, failures, km and cost by period'),
    icon: ChartColumn,
    group: tr('Análisis', 'Analysis'),
  },
  {
    to: '/equipo',
    label: tr('Equipo', 'Team'),
    description: tr('Personas, roles e invitaciones', 'People, roles and invitations'),
    icon: Users,
    group: tr('Empresa', 'Company'),
  },
  {
    to: '/integraciones',
    label: tr('Integraciones', 'Integrations'),
    description: tr('Claves de API y webhooks', 'API keys and webhooks'),
    icon: Plug,
    group: tr('Empresa', 'Company'),
    adminOnly: true,
  },
  {
    to: '/configuracion',
    label: tr('Configuración', 'Settings'),
    description: tr('Datos de la empresa y preferencias', 'Company details and preferences'),
    icon: Settings,
    group: tr('Empresa', 'Company'),
  },
]

export const REVIEW_SECTION = {
  to: '/clientes?vista=revisar',
  label: tr('Ubicar clientes en el mapa', 'Place customers on the map'),
  icon: MapPinned,
}

/** The sections a role sees in the sidebar and the command palette. */
export function sectionsFor(admin: boolean): Section[] {
  return SECTIONS.filter((section) => admin || !section.adminOnly)
}

export function sectionOf(pathname: string): Section | undefined {
  return SECTIONS.find((section) => pathname === section.to || pathname.startsWith(`${section.to}/`))
}
