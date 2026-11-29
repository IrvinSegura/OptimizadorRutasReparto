// Helpers shared by the load tests: API calls that fail loudly during setup, and the synthetic organizations they
// run against. Everything is made up and lives only in the isolated load-test stack (loadtest/compose.yml).
import http from 'k6/http'
import { fail } from 'k6'
import { uuidv4 } from './uuid.js'

export const API = __ENV.API_URL || 'http://localhost:8090'
export const PIN = '4826'
export const PASSWORD = 'carga-de-prueba-2026'

// Monterrey has no daylight saving time since 2022: the organizations' service day is UTC-6
export function today() {
  return new Date(Date.now() - 6 * 3600_000).toISOString().slice(0, 10)
}

export function headers(token, extra = {}) {
  const result = { Accept: 'application/json', ...extra }
  if (token) {
    result.Authorization = `Bearer ${token}`
  }
  return result
}

// For setup only: any error stops the test, since every later number would be meaningless
export function call(token, method, path, body, params = {}) {
  const isJson = body !== undefined && typeof body !== 'string' && !(body instanceof ArrayBuffer) && !body.file
  const response = http.request(method, API + path, isJson ? JSON.stringify(body) : body, {
    headers: headers(token, isJson ? { 'Content-Type': 'application/json' } : {}),
    timeout: '120s',
    tags: { name: 'setup' },
    ...params,
  })
  if (response.status >= 300) {
    fail(`${method} ${path}: ${response.status} ${response.body}`)
  }
  return response.body ? response.json() : null
}

function csv(token, path, name, content) {
  return call(token, 'POST', path, { file: http.file(content, name, 'text/csv') })
}

// The same pseudo-random sequence every run, so every run plans the same city
function generator(seed) {
  let state = seed
  return () => {
    state = (state * 16_807) % 2_147_483_647
    return (state - 1) / 2_147_483_646
  }
}

const DAYS = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']

/**
 * A distributor with one depot in Apodaca, `trucks` trucks with their drivers and `orders` stores around Monterrey,
 * each with one order for today. Box capacity `truckBoxes` and 10 boxes per order decide how many trucks it takes.
 */
export function createOrganization({ name, trucks, orders, truckBoxes, seed }) {
  const random = generator(seed)
  const email = `${name.toLowerCase().replace(/[^a-z0-9]+/g, '-')}-${Date.now()}@carga.test`
  const { accessToken: token } = call(null, 'POST', '/api/v1/auth/register', {
    email,
    password: PASSWORD,
    displayName: 'Despacho',
    organizationName: name,
    timeZone: 'America/Monterrey',
    acceptTerms: true,
  })
  const depot = call(token, 'POST', '/api/v1/depots', {
    name: 'CEDIS Apodaca',
    address: 'Carretera Miguel Alemán km 20, Apodaca, N.L.',
    latitude: 25.7781,
    longitude: -100.188,
    loadingOpens: '05:00',
    loadingCloses: '10:00',
  })
  const drivers = []
  for (let i = 1; i <= trucks; i++) {
    const vehicle = call(token, 'POST', '/api/v1/vehicles', {
      name: `Camión ${i}`,
      plate: `NL-${String(seed % 1000).padStart(3, '0')}-${String(i).padStart(3, '0')}`,
      type: 'TRUCK_3_5T',
      capacity: [1_500_000, truckBoxes],
      skills: [],
      depotId: depot.id,
      status: 'ACTIVE',
    })
    drivers.push(call(token, 'POST', '/api/v1/drivers', {
      fullName: `Chofer ${i}`,
      phone: `+52 81 5551 ${String(i).padStart(4, '0')}`,
      licenseNumber: `NL-CARGA-${seed}-${i}`,
      licenseExpiresOn: '2030-12-31',
      defaultVehicleId: vehicle.id,
      maxWorkMinutes: 720,
      shifts: Object.fromEntries(DAYS.map((day) => [day, { starts: '06:00', ends: '20:00' }])),
    }).id)
  }

  let customers = 'codigo,nombre,direccion,ciudad,latitud,longitud,minutos_servicio,ventanas,dias\n'
  let lines = 'referencia,cliente,peso_kg,cajas,cobro\n'
  for (let i = 1; i <= orders; i++) {
    const code = `C-${String(i).padStart(4, '0')}`
    const latitude = (25.6 + random() * 0.2).toFixed(6)
    const longitude = (-100.42 + random() * 0.26).toFixed(6)
    // A third of the stores receive only in the morning, as in the demo data
    const window = i % 3 === 0 ? '08:00-13:00' : ''
    customers += `${code},Tienda ${i},Av. Juárez ${100 + i},Monterrey,${latitude},${longitude},${4 + Math.floor(random() * 5)},${window},todos\n`
    lines += `CARGA-${seed}-${String(i).padStart(4, '0')},${code},${20 + Math.floor(random() * 60)},10,${200 + Math.floor(random() * 800)}.00\n`
  }
  csv(token, '/api/v1/customers/import', 'clientes.csv', customers)
  const report = csv(token, `/api/v1/orders/import?serviceDate=${today()}`, 'pedidos.csv', lines)
  if (report.errors && report.errors.length) {
    fail(`${name}: ${report.errors.length} orders were rejected: ${JSON.stringify(report.errors[0])}`)
  }
  return { name, email, token, drivers }
}

export function signIn(email) {
  const response = http.post(`${API}/api/v1/auth/login`, JSON.stringify({ email, password: PASSWORD }), {
    headers: headers(null, { 'Content-Type': 'application/json' }),
    tags: { name: 'POST /auth/login' },
  })
  return response.status === 200 ? response.json('accessToken') : null
}

export function newScenario(token, timeLimitSeconds) {
  const plan = call(token, 'POST', '/api/v1/plans', {
    serviceDate: today(),
    name: `Carga ${uuidv4().slice(0, 8)}`,
    timeLimitSeconds,
  })
  return plan.summary ? plan.summary.id : plan.id
}

export function scenarioSummary(token, id, tags) {
  const response = http.get(`${API}/api/v1/plans?date=${today()}`, { headers: headers(token), tags })
  if (response.status !== 200) {
    return null
  }
  return response.json().find((found) => found.id === id) || null
}
