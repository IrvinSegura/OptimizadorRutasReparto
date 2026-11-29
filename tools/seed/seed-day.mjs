// Plays today in the demo organization so every screen has something to show: names the stores, plans and publishes
// the day, and acts as each driver up to the current time (deliveries with photo and signature, payments, a partial
// delivery, failed stops, incidents and GPS). Run `npm run seed` first, then `npm run seed:day`; running it again
// later moves the day forward. Only for local development: it signs in with the public demo account.

import { createHash } from 'node:crypto'
import { crc32, deflateSync } from 'node:zlib'

const API = process.env.API_URL ?? 'http://localhost:8080'
const ACCOUNT = { email: 'demo@planeador.test', password: 'rutas-de-prueba-2026' }
const PIN = '4826'
const MINUTE = 60_000

async function call(token, method, path, body, raw) {
  const headers = { Accept: 'application/json' }
  if (token) {
    headers.Authorization = `Bearer ${token}`
  }
  if (body !== undefined) {
    headers['Content-Type'] = raw?.type ?? 'application/json'
  }
  const response = await fetch(API + path, {
    method,
    headers,
    body: body === undefined ? undefined : raw ? body : JSON.stringify(body),
  })
  const text = await response.text()
  const json = text ? JSON.parse(text) : null
  if (!response.ok) {
    throw new Error(`${method} ${path}: ${response.status} ${json?.code ?? ''} ${json?.detail ?? text}`)
  }
  return json
}

// The same id for the same thing on every run, so actions and files sent again are recognized as duplicates
function uuid(text) {
  const hex = createHash('sha1').update(text).digest('hex')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-5${hex.slice(13, 16)}-${((parseInt(hex[16], 16) & 3) | 8).toString(16)}${hex.slice(17, 20)}-${hex.slice(20, 32)}`
}

function localDate(date = new Date()) {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

const iso = (time) => new Date(time).toISOString()

// --- Pictures: a tiny PNG writer, enough for a delivery photo and a signature -------------------------------------

function canvas(width, height, [r, g, b]) {
  const pixels = new Uint8Array(width * height * 3)
  for (let i = 0; i < width * height; i++) {
    pixels.set([r, g, b], i * 3)
  }
  const rect = (x, y, w, h, color) => {
    for (let row = Math.max(0, y); row < Math.min(height, y + h); row++) {
      for (let col = Math.max(0, x); col < Math.min(width, x + w); col++) {
        pixels.set(color, (row * width + col) * 3)
      }
    }
  }
  const png = () => {
    const raw = Buffer.alloc((width * 3 + 1) * height)
    for (let row = 0; row < height; row++) {
      Buffer.from(pixels.buffer, row * width * 3, width * 3).copy(raw, row * (width * 3 + 1) + 1)
    }
    const chunk = (type, data) => {
      const length = Buffer.alloc(4)
      length.writeUInt32BE(data.length)
      const crc = Buffer.alloc(4)
      crc.writeUInt32BE(crc32(Buffer.concat([Buffer.from(type), data])))
      return Buffer.concat([length, Buffer.from(type), data, crc])
    }
    const header = Buffer.alloc(13)
    header.writeUInt32BE(width, 0)
    header.writeUInt32BE(height, 4)
    header.set([8, 2, 0, 0, 0], 8)
    return Buffer.concat([
      Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
      chunk('IHDR', header),
      chunk('IDAT', deflateSync(raw)),
      chunk('IEND', Buffer.alloc(0)),
    ])
  }
  return { rect, png }
}

const WALLS = [[244, 226, 198], [207, 228, 214], [214, 225, 245], [246, 214, 205], [236, 232, 214]]

// Boxes left at the store's counter
function deliveryPhoto(seed) {
  const picture = canvas(360, 270, WALLS[seed % WALLS.length])
  picture.rect(0, 190, 360, 80, [176, 170, 160])
  picture.rect(20, 40, 120, 150, [120, 86, 60])
  picture.rect(30, 50, 100, 60, [190, 220, 240])
  const boxes = 2 + (seed % 3)
  for (let i = 0; i < boxes; i++) {
    const x = 170 + (i % 2) * 78
    const y = 190 - 58 * (Math.floor(i / 2) + 1)
    picture.rect(x, y, 72, 56, [205, 160, 105])
    picture.rect(x + 32, y, 8, 56, [180, 135, 85])
    picture.rect(x + 8, y + 10, 20, 12, [250, 250, 250])
  }
  return picture.png()
}

// A closed metal shutter
function closedPhoto() {
  const picture = canvas(360, 270, [214, 210, 202])
  picture.rect(40, 30, 280, 200, [150, 156, 164])
  for (let y = 36; y < 230; y += 14) {
    picture.rect(40, y, 280, 3, [118, 124, 132])
  }
  picture.rect(150, 214, 60, 10, [70, 70, 70])
  picture.rect(0, 230, 360, 40, [176, 170, 160])
  return picture.png()
}

function signature(seed) {
  const picture = canvas(360, 140, [255, 255, 255])
  const a = 1 + (seed % 4) * 0.35
  for (let t = 0; t < 1; t += 0.0015) {
    const x = 30 + t * 300
    const y = 75 + Math.sin(t * Math.PI * (4 + a)) * 28 * (1 - t * 0.5) + Math.sin(t * 40 + seed) * 6
    picture.rect(Math.round(x) - 1, Math.round(y) - 1, 3, 3, [25, 45, 120])
  }
  picture.rect(30, 112, 300, 2, [200, 200, 200])
  return picture.png()
}

// --- Stores -------------------------------------------------------------------------------------------------------

const KINDS = ['Abarrotes', 'Mini Súper', 'Tienda', 'Abarrotes', 'Depósito', 'Miscelánea', 'Súper', 'Cremería']
const NAMES = ['Doña Mary', 'El Güero', 'La Esperanza', 'San Judas', 'Los Pinos', 'La Bendición', 'El Sol', 'Lupita',
  'Don Chuy', 'La Esquina', 'Santa Fe', 'El Ahorro', 'La Paloma', 'Las Palmas', 'Mi Tiendita', 'El Nogal',
  'Linda Vista', 'Reyna', 'Cumbres', 'Del Valle']
const PEOPLE = ['María López', 'José Garza', 'Lupita Treviño', 'Ramiro Cantú', 'Ana Villarreal', 'Jesús Salinas',
  'Rosa Elizondo', 'Juan Martínez', 'Carmen Rodríguez', 'Luis González', 'Patricia Leal', 'Héctor Guerra',
  'Sofía Hernández', 'Miguel Flores', 'Laura Sánchez', 'Raúl Cavazos', 'Elena Ramírez', 'Óscar Medina',
  'Verónica Torres', 'Arturo Pérez']

async function nameStores(token) {
  const page = await call(token, 'GET', '/api/v1/customers?size=500')
  let changed = 0
  for (const customer of page.items) {
    const number = Number(customer.code?.replace(/\D/g, ''))
    if (!customer.code?.startsWith('D-') || !Number.isFinite(number) || !/^Tienda \d+$/.test(customer.name)) {
      continue
    }
    const i = number - 1
    await call(token, 'PUT', `/api/v1/customers/${customer.id}`, {
      code: customer.code,
      name: `${KINDS[i % KINDS.length]} ${NAMES[(i * 7 + Math.floor(i / 40)) % NAMES.length]}`,
      contactName: PEOPLE[i % PEOPLE.length],
      phone: `+52 81 ${String(8100_0000 + number * 1_379).replace(/(\d{4})(\d{4})/, '$1 $2')}`,
      email: `tienda.${customer.code.toLowerCase().replace('-', '')}@demo.test`,
    })
    changed++
  }
  console.log(changed ? `Tiendas con nombre, contacto y correo: ${changed}` : 'Las tiendas ya tienen nombre')
}

// --- The day's plan -----------------------------------------------------------------------------------------------

async function publishDay(token, date) {
  const routes = await call(token, 'GET', `/api/v1/routes?date=${date}`)
  if (routes.length > 0) {
    console.log(`El ${date} ya tiene ${routes.length} rutas publicadas`)
    return routes
  }
  const orders = await call(token, 'GET', `/api/v1/orders?date=${date}&size=1`)
  if (orders.total === 0) {
    throw new Error(`El ${date} no tiene pedidos: corre primero npm run seed`)
  }
  const plan = await call(token, 'POST', '/api/v1/plans', { serviceDate: date, name: 'Plan del día', timeLimitSeconds: 15 })
  await call(token, 'POST', `/api/v1/plans/${plan.summary?.id ?? plan.id}/solve`)
  const id = plan.summary?.id ?? plan.id
  process.stdout.write('Optimizando')
  for (;;) {
    await new Promise((resolve) => setTimeout(resolve, 2_000))
    const summary = (await call(token, 'GET', `/api/v1/plans?date=${date}`)).find((found) => found.id === id)
    process.stdout.write('.')
    if (summary.finished && summary.status !== 'SOLVING') {
      console.log(` ${summary.kpis.vehiclesUsed} camiones, ${summary.kpis.assignedOrders} pedidos`)
      break
    }
  }
  await call(token, 'POST', `/api/v1/plans/${id}/publish`)
  // The routes are built in the background after the plan is published, so wait for them
  for (let tries = 0; tries < 30; tries++) {
    const published = await call(token, 'GET', `/api/v1/routes?date=${date}`)
    if (published.length > 0) {
      return published
    }
    await new Promise((resolve) => setTimeout(resolve, 1_000))
  }
  throw new Error(`El plan del ${date} se publicó, pero sus rutas no aparecieron en 30 segundos`)
}

// --- Each driver's day --------------------------------------------------------------------------------------------

// How each route goes, in vehicle order: minutes late leaving the depot and late by the last stop
const SCENARIOS = [
  { name: 'terminada', startLate: 4, lateByEnd: 6, finish: true, incident: 'OTHER' },
  { name: 'retrasada', startLate: 8, lateByEnd: 38 },
  { name: 'con problemas', startLate: 12, lateByEnd: 22, failAt: 2, partialAt: 4, incident: 'TRAFFIC' },
  { name: 'salió tarde', startLate: 55, lateByEnd: 62, farAt: 1, incident: 'VEHICLE_BREAKDOWN' },
  { name: 'sin salir' },
]
const PAYMENTS = ['CASH', 'TRANSFER', 'CREDIT', 'CASH', 'CARD']
const RECEIVERS = ['María', 'José', 'Lupita', 'Ramiro', 'Ana', 'Jesús', 'Rosa', 'Don Héctor']
const INCIDENTS = {
  OTHER: 'El cliente pidió dejar la mercancía en la bodega de atrás.',
  TRAFFIC: 'Cierre por obras en Av. Constitución, desvío de unos 20 minutos.',
  VEHICLE_BREAKDOWN: 'Llanta baja al salir del CEDIS; ya se cambió, seguimos la ruta.',
}

async function driverSession(token, driverId) {
  const activation = await call(token, 'POST', `/api/v1/drivers/${driverId}/devices/activation`)
  return call(null, 'POST', '/api/v1/auth/driver/activation', {
    token: activation.token,
    pin: PIN,
    deviceName: 'Celular de prueba',
  })
}

const lat = (point) => point.latitude ?? point.lat
const lon = (point) => point.longitude ?? point.lon ?? point.lng

async function playRoute(driver, scenario, routeIndex, now) {
  const day = await call(driver, 'GET', '/api/v1/driver/routes/today')
  const route = day.route
  if (!route) {
    return null
  }
  const stops = route.stops.filter((stop) => stop.status !== 'CANCELLED').sort((a, b) => a.sequence - b.sequence)
  const safe = now - 3 * MINUTE
  const start = Date.parse(route.plannedStart) + scenario.startLate * MINUTE
  if (start > safe) {
    return { route, done: 0 }
  }

  // When each stop really happened: later and later as the day goes, squeezed into the past for a finished route
  const times = stops.map((stop, i) => {
    const late = (scenario.startLate + (scenario.lateByEnd - scenario.startLate) * (i / Math.max(1, stops.length - 1))) * MINUTE
    const arrive = Date.parse(stop.plannedArrival) + late
    return { arrive, depart: arrive + stop.serviceSeconds * 1_000 + ((i * 37) % 4) * MINUTE }
  })
  if (scenario.finish) {
    const end = now - 25 * MINUTE
    const last = times[times.length - 1].depart
    if (last > end) {
      const squeeze = (end - start) / (last - start)
      times.forEach((time) => {
        time.arrive = start + (time.arrive - start) * squeeze
        time.depart = start + (time.depart - start) * squeeze
      })
    }
  }
  let done = scenario.finish ? stops.length : times.filter((time) => time.depart < safe).length
  done = scenario.finish ? done : Math.min(done, stops.length - 2)

  const action = (kind, at, fields = {}) => ({
    clientActionId: uuid(`${route.id}:${fields.stopId ?? ''}:${kind}`),
    kind,
    deviceTime: iso(at),
    routeId: route.id,
    ...fields,
  })
  const send = async (actions) => {
    for (let i = 0; i < actions.length; i += 100) {
      const { results } = await call(driver, 'POST', '/api/v1/driver/actions:batch', { actions: actions.slice(i, i + 100) })
      for (const result of results.filter((found) => found.result === 'REJECTED' || found.result === 'RETRY')) {
        console.warn(`  ${result.result} ${result.code}: ${result.message}`)
      }
    }
  }
  const upload = async (id, png) => {
    await call(driver, 'PUT', `/api/v1/driver/files/${id}`, png, { type: 'image/png' })
    return id
  }

  if (route.status === 'ASSIGNED') {
    await send([action('START_ROUTE', start, { odometerKm: 48_200 + routeIndex * 3_517, latitude: lat(route.depot), longitude: lon(route.depot) })])
  }

  // GPS: leaving the depot, at each stop, and now on the way to the next one
  const points = [{ at: start, point: route.depot }]
  for (let i = 0; i < done; i++) {
    points.push({ at: times[i].arrive - MINUTE, point: stops[i].point }, { at: times[i].depart, point: stops[i].point })
  }
  const next = stops[done]
  if (next) {
    const from = done === 0 ? route.depot : stops[done - 1].point
    const share = times[done].arrive < safe ? 1 : 0.6
    points.push({
      at: now - MINUTE,
      point: { latitude: lat(from) + (lat(next.point) - lat(from)) * share, longitude: lon(from) + (lon(next.point) - lon(from)) * share },
    })
  } else if (scenario.finish) {
    points.push({ at: now - 12 * MINUTE, point: route.depot })
  }
  await call(driver, 'POST', '/api/v1/driver/locations:batch', {
    routeId: route.id,
    points: points
      .filter(({ at }) => at >= start && at < now)
      .map(({ at, point }, i) => ({
        recordedAt: iso(at),
        latitude: lat(point),
        longitude: lon(point),
        accuracy: 8,
        speed: 0,
        heading: 0,
        battery: Math.max(15, 96 - i * 2),
      })),
  })

  const actions = []
  for (let i = 0; i < done; i++) {
    const stop = stops[i]
    const { arrive, depart } = times[i]
    const near = i === scenario.farAt ? 0.006 : 0.0001 * ((i % 3) - 1)
    const where = { stopId: stop.id, latitude: lat(stop.point) + near, longitude: lon(stop.point) + near }
    if (stop.status !== 'PENDING' && stop.status !== 'ARRIVED') {
      continue
    }
    if (i === scenario.failAt) {
      const photo = await upload(uuid(`${stop.id}:closed`), closedPhoto())
      actions.push(action('ARRIVE', arrive, where), action('FAIL', arrive + 6 * MINUTE, {
        ...where,
        reason: 'CUSTOMER_CLOSED',
        notes: 'Cortina abajo y nadie contestó el teléfono; se intenta mañana.',
        photoIds: [photo],
      }))
      continue
    }
    const photo = await upload(uuid(`${stop.id}:photo`), deliveryPhoto(i + routeIndex))
    const signed = await upload(uuid(`${stop.id}:signature`), signature(i + routeIndex * 3))
    const partial = i === scenario.partialAt
    const method = PAYMENTS[(i + routeIndex) % PAYMENTS.length]
    const due = stop.amountDueCents
    const collected = method === 'CREDIT' ? 0
      : partial ? Math.round(due * 0.8)
        : (i + routeIndex) % 7 === 3 ? Math.round(due * 0.5 / 100) * 100 : due
    actions.push(action('ARRIVE', arrive, where), action('DELIVER', depart, {
      ...where,
      receivedBy: i % 4 === 2 ? 'Empleado de mostrador' : RECEIVERS[(i + routeIndex) % RECEIVERS.length],
      orders: stop.orders.map((order) => ({
        orderId: order.orderId,
        outcome: partial ? 'PARTIALLY_DELIVERED' : 'DELIVERED',
        reason: partial ? 'Faltaron 2 cajas en el camión' : null,
      })),
      photoIds: [photo],
      signatureId: signed,
      amountCollectedCents: collected,
      paymentMethod: method,
      returnedContainers: (i * 5 + routeIndex) % 4,
    }))
    if (scenario.incident && i === 1) {
      actions.push(action('REPORT_INCIDENT', depart + 4 * MINUTE, {
        incidentId: uuid(`${route.id}:incident`),
        incidentKind: scenario.incident,
        description: INCIDENTS[scenario.incident],
        latitude: lat(stop.point),
        longitude: lon(stop.point),
      }))
    }
  }
  // Standing at the next store right now
  if (next && !scenario.finish && times[done].arrive < safe && next.status === 'PENDING') {
    actions.push(action('ARRIVE', times[done].arrive, { stopId: next.id, latitude: lat(next.point), longitude: lon(next.point) }))
  }
  await send(actions)

  if (scenario.finish && route.status !== 'COMPLETED') {
    const after = (await call(driver, 'GET', '/api/v1/driver/routes/today')).route
    const cash = after.stops
      .filter((stop) => stop.proof?.paymentMethod === 'CASH')
      .reduce((sum, stop) => sum + (stop.proof.amountCollectedCents ?? 0), 0)
    await send([
      action('CLOSE_CASH', now - 10 * MINUTE, { cashCountedCents: cash, notes: 'Cuadra con las cobranzas del día.' }),
      action('COMPLETE_ROUTE', now - 9 * MINUTE, { odometerKm: 48_200 + routeIndex * 3_517 + 96 }),
    ])
  }
  return { route, done }
}

// --- Run ----------------------------------------------------------------------------------------------------------

const { accessToken: token } = await call(null, 'POST', '/api/v1/auth/login', ACCOUNT)
const date = localDate()
await nameStores(token)
const routes = await publishDay(token, date)
const vehicles = await call(token, 'GET', '/api/v1/vehicles')
const drivers = await call(token, 'GET', '/api/v1/drivers')
const order = (route) => vehicles.findIndex((vehicle) => vehicle.id === route.vehicleId)
const sorted = [...routes].sort((a, b) => order(a) - order(b))
const now = Date.now()

for (const [index, route] of sorted.entries()) {
  const scenario = SCENARIOS[Math.min(index, SCENARIOS.length - 1)]
  const driverId = route.driverId ?? drivers.find((driver) => driver.defaultVehicleId === route.vehicleId)?.id
  if (!scenario.name || scenario.startLate === undefined || !driverId) {
    console.log(`${route.vehicleName ?? `Ruta ${index + 1}`}: ${scenario.name}`)
    continue
  }
  const session = await driverSession(token, driverId)
  const played = await playRoute(session.accessToken, scenario, index, now)
  console.log(`${played?.route.vehicleName ?? `Ruta ${index + 1}`}: ${scenario.name}, ${played?.done ?? 0} paradas cerradas`)
}

// The finished route's incident was dealt with; the others stay open for the panel
const incidents = await call(token, 'GET', `/api/v1/incidents?date=${date}`).catch(() => [])
for (const incident of incidents) {
  if (incident.routeId === sorted[0]?.id && incident.status === 'OPEN') {
    await call(token, 'POST', `/api/v1/incidents/${incident.id}/resolve`, { notes: 'Atendido por el supervisor.' })
  }
}
console.log(`Listo. Entra al panel con ${ACCOUNT.email} y abre Monitoreo del ${date}.`)
