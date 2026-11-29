// Fills a local API with a demo organization to try the panel: a depot in Apodaca, trucks with drivers, customers
// around Monterrey and the orders of today and tomorrow. Run it with the API up: `npm run seed` (API_URL changes
// the address).
// `npm run seed:names` (--names) only gives the drivers of an older demo, called "Chofer 1" to "Chofer 6", their
// names. Only for local development: the account below is public.

const API = process.env.API_URL ?? 'http://localhost:8080'
const ACCOUNT = {
  email: 'demo@planeador.test',
  password: 'rutas-de-prueba-2026',
  displayName: 'Demo',
  organizationName: 'Distribuidora Demo',
  timeZone: 'America/Monterrey',
}
const CUSTOMERS = 80
const TRUCKS = 6
// Made-up people: the panel shows each driver by name, as the office knows them
const DRIVER_NAMES = ['Juan Pérez', 'Miguel Hernández', 'José Luis García', 'Ricardo Martínez', 'Alejandro Torres', 'Fernando Ramírez']
const ONLY_NAMES = process.argv.includes('--names')

let token = null

async function call(method, path, body, form) {
  const headers = { Accept: 'application/json' }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
  }
  const response = await fetch(API + path, {
    method,
    headers,
    body: form ?? (body === undefined ? undefined : JSON.stringify(body)),
  })
  const text = await response.text()
  const json = text ? JSON.parse(text) : null
  if (!response.ok) {
    const error = new Error(`${method} ${path}: ${response.status} ${json?.code ?? ''} ${json?.detail ?? text}`)
    error.status = response.status
    throw error
  }
  return json
}

function upload(path, name, csv) {
  const form = new FormData()
  form.append('file', new Blob([csv], { type: 'text/csv' }), name)
  return call('POST', path, undefined, form)
}

// The same pseudo-random sequence every run, so the demo day looks the same
let seed = 7
function random() {
  seed = (seed * 16_807) % 2_147_483_647
  return (seed - 1) / 2_147_483_646
}

function dayFromToday(days) {
  const date = new Date()
  date.setDate(date.getDate() + days)
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

async function signIn() {
  try {
    token = (await call('POST', '/api/v1/auth/login', { email: ACCOUNT.email, password: ACCOUNT.password })).accessToken
    return false
  } catch (error) {
    if (error.status !== 401) {
      throw error
    }
    token = (await call('POST', '/api/v1/auth/register', { ...ACCOUNT, acceptTerms: true })).accessToken
    return true
  }
}

// Made-up numbers in the 81 area code; the API asks for a phone and a license for every driver
const demoPhone = (i) => `+52 81 5550 ${String(i).padStart(4, '0')}`
const demoLicense = (i) => `NL-DEMO-${String(i).padStart(4, '0')}`

// Earlier demos named the drivers "Chofer 1" to "Chofer 6", some without the phone and license the API now asks for;
// the update sends the driver back whole with its name and whatever was missing
async function nameDrivers() {
  let renamed = 0
  for (const driver of await call('GET', '/api/v1/drivers')) {
    const number = /^Chofer (\d+)$/.exec(driver.fullName)?.[1]
    if (!number) {
      continue
    }
    const { id, licenseExpiresSoon: _, ...rest } = driver
    const i = Number(number)
    await call('PUT', `/api/v1/drivers/${id}`, {
      ...rest,
      fullName: DRIVER_NAMES[(i - 1) % DRIVER_NAMES.length],
      phone: rest.phone || demoPhone(i),
      licenseNumber: rest.licenseNumber || demoLicense(i),
      licenseExpiresOn: rest.licenseExpiresOn ?? '2030-12-31',
    })
    renamed++
  }
  return renamed
}

const created = await signIn()
console.log(created ? `Cuenta creada: ${ACCOUNT.email}` : `Cuenta existente: ${ACCOUNT.email}`)

const renamed = await nameDrivers()
if (renamed > 0 || ONLY_NAMES) {
  console.log(`Choferes renombrados: ${renamed}`)
}
if (ONLY_NAMES) {
  process.exit(0)
}

if ((await call('GET', '/api/v1/depots')).length === 0) {
  const depot = await call('POST', '/api/v1/depots', {
    name: 'CEDIS Apodaca',
    address: 'Carretera Miguel Alemán km 20, Apodaca, N.L.',
    latitude: 25.7781,
    longitude: -100.188,
    loadingOpens: '05:00',
    loadingCloses: '09:00',
  })
  const days = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']
  for (let i = 1; i <= TRUCKS; i++) {
    const vehicle = await call('POST', '/api/v1/vehicles', {
      name: `Camión ${i}`,
      plate: `NL-${String(i).padStart(3, '0')}-D`,
      type: 'TRUCK_3_5T',
      capacity: [1_500_000, 120],
      skills: i === 1 ? ['REFRIGERATED'] : [],
      depotId: depot.id,
      status: 'ACTIVE',
    })
    await call('POST', '/api/v1/drivers', {
      fullName: DRIVER_NAMES[(i - 1) % DRIVER_NAMES.length],
      phone: demoPhone(i),
      licenseNumber: demoLicense(i),
      licenseExpiresOn: '2030-12-31',
      defaultVehicleId: vehicle.id,
      maxWorkMinutes: 540,
      shifts: Object.fromEntries(days.map((day) => [day, { starts: '07:00', ends: '16:00' }])),
    })
  }
  console.log(`Almacén, ${TRUCKS} camiones y ${TRUCKS} choferes`)
}

let customers = 'codigo,nombre,direccion,ciudad,latitud,longitud,minutos_servicio,ventanas,dias\n'
const lines = []
for (let i = 1; i <= CUSTOMERS; i++) {
  const latitude = (25.6 + random() * 0.2).toFixed(6)
  const longitude = (-100.42 + random() * 0.26).toFixed(6)
  const window = i % 3 === 0 ? '08:00-12:00' : ''
  customers += `D-${String(i).padStart(3, '0')},Tienda ${i},Av. Juárez ${100 + i},Monterrey,${latitude},${longitude},${5 + Math.floor(random() * 6)},${window},todos\n`
  lines.push(`D-${String(i).padStart(3, '0')},${40 + Math.floor(random() * 100)},${2 + Math.floor(random() * 8)},${300 + Math.floor(random() * 2_000)}.00`)
}
// References are unique across days, so each day's carry the date: DEMO-1113-0001
const ordersOf = (date) => {
  const day = date.slice(5).replace('-', '')
  return 'referencia,cliente,peso_kg,cajas,cobro\n'
    + lines.map((line, i) => `DEMO-${day}-${String(i + 1).padStart(4, '0')},${line}\n`).join('')
}
// Imported once: importing again would undo what seed-day changed (names, contacts)
if ((await call('GET', '/api/v1/customers?size=1')).total === 0) {
  const customerReport = await upload('/api/v1/customers/import', 'clientes.csv', customers)
  console.log(`Clientes: ${customerReport.created} nuevos, ${customerReport.updated} actualizados`)
} else {
  console.log('Los clientes ya existen')
}

// Today's orders are the ones `npm run seed:day` plans and plays; tomorrow's are left to plan in the panel. Without
// today's, seed:day on a fresh database failed until the next day (caught by tools/seed/smoke.mjs)
for (const date of [dayFromToday(0), dayFromToday(1)]) {
  const existing = await call('GET', `/api/v1/orders?date=${date}&size=1`)
  const cancelled = await call('GET', `/api/v1/orders?date=${date}&status=CANCELLED&size=1`)
  if (existing.total - cancelled.total === 0) {
    const orderReport = await upload(`/api/v1/orders/import?serviceDate=${date}`, 'pedidos.csv', ordersOf(date))
    console.log(`Pedidos del ${date}: ${orderReport.created}${orderReport.errors.length ? `, ${orderReport.errors.length} errores` : ''}`)
  } else {
    console.log(`El ${date} ya tiene ${existing.total} pedidos`)
  }
}
console.log(`Listo. Entra al panel con ${ACCOUNT.email}; la contraseña está en tools/seed/seed-demo.mjs.`)
