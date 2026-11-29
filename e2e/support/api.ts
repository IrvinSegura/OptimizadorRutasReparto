import { randomUUID } from 'node:crypto'
import { API_URL, TIME_ZONE } from './env'

// Data for the flows, made through the API the same way tools/seed/seed-demo.mjs does it: what the test is not
// about is prepared here, so each test drives in the browser only the screens it checks.

export const PASSWORD = 'rutas-de-prueba-2026'
export const PIN = '4826'

export class ApiClient {
  constructor(readonly token: string | null = null) {}

  async call<T>(method: string, path: string, body?: unknown, form?: FormData): Promise<T> {
    const headers: Record<string, string> = { Accept: 'application/json' }
    if (this.token) {
      headers.Authorization = `Bearer ${this.token}`
    }
    if (body !== undefined) {
      headers['Content-Type'] = 'application/json'
    }
    const response = await fetch(API_URL + path, {
      method,
      headers,
      body: form ?? (body === undefined ? undefined : JSON.stringify(body)),
    })
    const text = await response.text()
    if (!response.ok) {
      throw new Error(`${method} ${path}: ${response.status} ${text}`)
    }
    return (text ? JSON.parse(text) : null) as T
  }

  upload<T>(path: string, name: string, csv: string): Promise<T> {
    const form = new FormData()
    form.append('file', new Blob([csv], { type: 'text/csv' }), name)
    return this.call<T>('POST', path, undefined, form)
  }
}

/** Today in the organizations' zone, as the API and the apps count it. */
export function today(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: TIME_ZONE }).format(new Date())
}

export interface Store {
  code: string
  name: string
  locationId: string
}

export interface Organization {
  api: ApiClient
  email: string
  date: string
  driverName: string
  vehicleName: string
  stores: Store[]
}

const DEPOT = { latitude: 25.7781, longitude: -100.188 }

// Three stores a few blocks from each other, so the optimizer has a real (if short) route to build
const STORES = [
  { code: 'E2E-1', name: 'Abarrotes La Esperanza', latitude: 25.6866, longitude: -100.3161 },
  { code: 'E2E-2', name: 'Mini Súper El Nogal', latitude: 25.6912, longitude: -100.3098 },
  { code: 'E2E-3', name: 'Cremería Santa Fe', latitude: 25.6801, longitude: -100.3225 },
]

/**
 * A new organization with one depot, one truck and its driver, three stores and one order for each today. Photo and
 * signature are optional, so a delivery can be recorded in the browser without a camera.
 */
export async function createOrganization(label: string): Promise<Organization> {
  const email = `e2e-${label}-${randomUUID().slice(0, 8)}@prueba.test`
  const anonymous = new ApiClient()
  const { accessToken } = await anonymous.call<{ accessToken: string }>('POST', '/api/v1/auth/register', {
    email,
    password: PASSWORD,
    displayName: 'Despacho E2E',
    organizationName: `Distribuidora E2E ${label}`,
    timeZone: TIME_ZONE,
    acceptTerms: true,
  })
  const api = new ApiClient(accessToken)

  const { id: _, name: __, createdAt: ___, updatedAt: ____, ...settings } = await api.call<Record<string, unknown>>(
    'GET',
    '/api/v1/organization',
  )
  await api.call('PUT', '/api/v1/organization/settings', { ...settings, requirePhoto: false, requireSignature: false })

  const depot = await api.call<{ id: string }>('POST', '/api/v1/depots', {
    name: 'CEDIS E2E',
    address: 'Carretera Miguel Alemán km 20, Apodaca, N.L.',
    ...DEPOT,
    loadingOpens: '05:00',
    loadingCloses: '09:00',
  })
  const vehicleName = 'Camión E2E'
  const vehicle = await api.call<{ id: string }>('POST', '/api/v1/vehicles', {
    name: vehicleName,
    plate: 'NL-E2E-01',
    type: 'TRUCK_3_5T',
    capacity: [1_500_000, 120],
    skills: [],
    depotId: depot.id,
    status: 'ACTIVE',
  })
  const driverName = 'Juan Pérez'
  const days = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']
  await api.call('POST', '/api/v1/drivers', {
    fullName: driverName,
    phone: '+52 81 5550 0001',
    licenseNumber: 'NL-E2E-0001',
    licenseExpiresOn: '2030-12-31',
    defaultVehicleId: vehicle.id,
    maxWorkMinutes: 540,
    shifts: Object.fromEntries(days.map((day) => [day, { starts: '07:00', ends: '16:00' }])),
  })

  let customers = 'codigo,nombre,direccion,ciudad,latitud,longitud,minutos_servicio,ventanas,dias\n'
  let orders = 'referencia,cliente,peso_kg,cajas,cobro\n'
  const date = today()
  STORES.forEach((store, i) => {
    customers += `${store.code},${store.name},Av. Juárez ${100 + i},Monterrey,${store.latitude},${store.longitude},5,,todos\n`
    orders += `E2E-${date.replaceAll('-', '')}-${i + 1},${store.code},${50 + i * 10},${3 + i},${500 + i * 100}.00\n`
  })
  await api.upload('/api/v1/customers/import', 'clientes.csv', customers)
  const imported = await api.upload<{ created: number; errors: unknown[] }>(
    `/api/v1/orders/import?serviceDate=${date}`,
    'pedidos.csv',
    orders,
  )
  if (imported.created !== STORES.length) {
    throw new Error(`Orders not imported: ${JSON.stringify(imported)}`)
  }

  const page = await api.call<{ items: { code: string; name: string; mainLocation: { id: string } }[] }>(
    'GET',
    '/api/v1/customers?size=50',
  )
  const stores = page.items.map((item) => ({ code: item.code, name: item.name, locationId: item.mainLocation.id }))
  return { api, email, date, driverName, vehicleName, stores }
}

interface PlanSummary {
  id: string
  status: string
  finished: boolean
}

export interface RouteView {
  id: string
  status: string
  stops: { id: string; status: string; customerName: string; customerCode: string | null }[]
}

/** Optimizes and publishes the day through the API, for the flows that start after the plan is out. */
export async function publishDay(org: Organization): Promise<RouteView> {
  const { api, date } = org
  const plan = await api.call<{ summary: { id: string } }>('POST', '/api/v1/plans', {
    serviceDate: date,
    name: 'Plan E2E',
    timeLimitSeconds: 5,
  })
  const id = plan.summary.id
  await api.call('POST', `/api/v1/plans/${id}/solve`)
  await until(async () => {
    const summary = (await api.call<PlanSummary[]>('GET', `/api/v1/plans?date=${date}`)).find((found) => found.id === id)
    return Boolean(summary?.finished && summary.status !== 'SOLVING')
  }, 'the plan to finish optimizing')
  await api.call('POST', `/api/v1/plans/${id}/publish`)
  return route(org)
}

/** The day's only route, once it exists (routes are built in the background after publishing). */
export async function route(org: Organization): Promise<RouteView> {
  let found: RouteView | undefined
  await until(async () => {
    const routes = await org.api.call<{ id: string }[]>('GET', `/api/v1/routes?date=${org.date}`)
    if (routes.length > 0) {
      const detail = await org.api.call<{ summary: { id: string; status: string }; stops: RouteView['stops'] }>(
        'GET',
        `/api/v1/routes/${routes[0].id}`,
      )
      found = { id: detail.summary.id, status: detail.summary.status, stops: detail.stops }
    }
    return Boolean(found)
  }, 'the published route')
  return found!
}

/** The driver leaves the depot from their phone, so customers see the truck on its way. */
export async function startRoute(org: Organization, routeId: string): Promise<void> {
  const drivers = await org.api.call<{ id: string }[]>('GET', '/api/v1/drivers')
  const activation = await org.api.call<{ token: string }>('POST', `/api/v1/drivers/${drivers[0].id}/devices/activation`)
  const session = await new ApiClient().call<{ accessToken: string }>('POST', '/api/v1/auth/driver/activation', {
    token: activation.token,
    pin: PIN,
    deviceName: 'Teléfono E2E',
  })
  const driver = new ApiClient(session.accessToken)
  const { results } = await driver.call<{ results: { result: string; message?: string }[] }>(
    'POST',
    '/api/v1/driver/actions:batch',
    {
      actions: [
        {
          clientActionId: randomUUID(),
          kind: 'START_ROUTE',
          deviceTime: new Date().toISOString(),
          routeId,
          ...DEPOT,
        },
      ],
    },
  )
  if (results.some((result) => result.result !== 'APPLIED' && result.result !== 'DUPLICATE')) {
    throw new Error(`START_ROUTE not applied: ${JSON.stringify(results)}`)
  }
}

/** The store's own page, /t/<token>, with links to each delivery's page. */
export async function storeLink(org: Organization, store: Store): Promise<string> {
  const { url } = await org.api.call<{ url: string }>('POST', `/api/v1/notifications/store-links/${store.locationId}`)
  return new URL(url).pathname
}

export async function until(check: () => Promise<boolean>, what: string, seconds = 60): Promise<void> {
  const deadline = Date.now() + seconds * 1_000
  while (Date.now() < deadline) {
    if (await check()) {
      return
    }
    await new Promise((resolve) => setTimeout(resolve, 1_000))
  }
  throw new Error(`Waited ${seconds} s for ${what}`)
}
