// A working day at scale: ORGS distributors with DRIVERS_PER_ORG trucks each (200 drivers by default) run their routes
// the way the driver app does, while their dispatchers watch Monitoreo.
//
// Each driver repeats the app's sync cycle (driver-app/src/sync.ts) every SYNC_SECONDS (15 s in the app): files up,
// queued actions, the GPS points recorded since the last cycle (one every 10 s, gps.ts) and the route downloaded again.
// Every minute it asks for its ETAs (etas.ts) and every STOP_MINUTES it finishes a stop: photo and signature uploaded,
// then ARRIVE and DELIVER in one batch. SYNC_SECONDS=3 squeezes five times the traffic into the same drivers.
//
// Setup builds the day through the API: organizations, fleets, 10 orders per truck, a plan per organization optimized
// and published, and a phone activated with a PIN for every driver.
import http from 'k6/http'
import exec from 'k6/execution'
import { check, fail, sleep } from 'k6'
import { Counter, Trend } from 'k6/metrics'
import { API, PIN, call, createOrganization, headers, newScenario, scenarioSummary, signIn, today } from './lib/api.js'
import { uuidv4 } from './lib/uuid.js'

const ORGS = Number(__ENV.ORGS || 5)
const DRIVERS_PER_ORG = Number(__ENV.DRIVERS_PER_ORG || 40)
const STOPS_PER_ROUTE = 10
const SYNC_SECONDS = Number(__ENV.SYNC_SECONDS || 15)
const STOP_MINUTES = Number(__ENV.STOP_MINUTES || 2)
const DURATION = __ENV.DURATION || '10m'
const DISPATCHERS_PER_ORG = 2

const deliveries = new Counter('deliveries')
const gpsPoints = new Counter('gps_points')
const rejectedActions = new Counter('rejected_actions')
const cycleTime = new Trend('driver_sync_cycle', true)

export const options = {
  setupTimeout: '20m',
  scenarios: {
    drivers: {
      executor: 'constant-vus',
      exec: 'driver',
      vus: ORGS * DRIVERS_PER_ORG,
      duration: DURATION,
    },
    dispatchers: {
      executor: 'constant-vus',
      exec: 'dispatcher',
      vus: ORGS * DISPATCHERS_PER_ORG,
      duration: DURATION,
    },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{name:POST /driver/locations:batch}': ['p(95)<300'],
    'http_req_duration{name:GET /driver/routes/today}': ['p(95)<500'],
    'http_req_duration{name:POST /driver/actions:batch}': ['p(95)<800'],
    'http_req_duration{name:PUT /driver/files}': ['p(95)<1000'],
    'http_req_duration{name:GET /routes}': ['p(95)<800'],
    rejected_actions: ['count==0'],
  },
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
}

// ---- Setup: the day, ready to drive ------------------------------------------------------------------------------

function planAndPublish(organizations) {
  // Every organization optimizes at once, as the morning rush would
  const plans = organizations.map((org) => {
    const id = newScenario(org.token, 30)
    call(org.token, 'POST', `/api/v1/plans/${id}/solve`)
    return id
  })
  organizations.forEach((org, i) => {
    for (let waited = 0; ; waited += 3) {
      const summary = scenarioSummary(org.token, plans[i], { name: 'setup' })
      if (summary && summary.finished && summary.status !== 'SOLVING') {
        if (!summary.feasible || summary.kpis.unassignedOrders > 0) {
          fail(`${org.name}: the plan is not usable (${summary.score}, ${summary.kpis.unassignedOrders} unassigned)`)
        }
        break
      }
      if (waited > 900) {
        fail(`${org.name}: the optimization did not finish in 15 minutes`)
      }
      sleep(3)
    }
    call(org.token, 'POST', `/api/v1/plans/${plans[i]}/publish`)
  })
}

function activatePhones(org) {
  const links = http.batch(org.drivers.map((driverId) => ({
    method: 'POST',
    url: `${API}/api/v1/drivers/${driverId}/devices/activation`,
    params: { headers: headers(org.token), tags: { name: 'setup' } },
  })))
  const sessions = http.batch(links.map((link) => {
    if (link.status !== 200 && link.status !== 201) {
      fail(`activation link: ${link.status} ${link.body}`)
    }
    return {
      method: 'POST',
      url: `${API}/api/v1/auth/driver/activation`,
      body: JSON.stringify({ token: link.json('token'), pin: PIN, deviceName: 'Teléfono de carga' }),
      params: { headers: headers(null, { 'Content-Type': 'application/json' }), tags: { name: 'setup' } },
    }
  }))
  return sessions.map((session) => {
    if (session.status !== 200 && session.status !== 201) {
      fail(`phone activation: ${session.status} ${session.body}`)
    }
    return session.json('accessToken')
  })
}

export function setup() {
  const started = Date.now()
  const organizations = []
  for (let i = 0; i < ORGS; i++) {
    organizations.push(createOrganization({
      name: `Distribuidora Carga ${i + 1}`,
      trucks: DRIVERS_PER_ORG,
      orders: DRIVERS_PER_ORG * STOPS_PER_ROUTE,
      // 10 boxes per order: exactly STOPS_PER_ROUTE orders fill a truck, so every driver gets a route
      truckBoxes: STOPS_PER_ROUTE * 10,
      seed: 1000 + i,
    }))
  }
  console.log(`Organizations and fleets ready in ${Math.round((Date.now() - started) / 1000)} s`)
  planAndPublish(organizations)
  console.log(`Plans published in ${Math.round((Date.now() - started) / 1000)} s`)
  const drivers = []
  for (const org of organizations) {
    activatePhones(org).forEach((token) => drivers.push({ token, org: org.name }))
  }
  console.log(`${drivers.length} phones activated in ${Math.round((Date.now() - started) / 1000)} s`)
  return { drivers, dispatchers: organizations.map((org) => ({ email: org.email })) }
}

// ---- Drivers -----------------------------------------------------------------------------------------------------

// A JPEG of the size the app sends (1600 px at quality 0.72 is about 200 KB) and a small PNG signature. The server
// checks the type by the first bytes; what follows is filler
function image(magic, size) {
  const bytes = new Uint8Array(size)
  bytes.set(magic)
  for (let i = magic.length; i < size; i++) {
    bytes[i] = (i * 31) & 0xff
  }
  return bytes.buffer
}
const PHOTO = image([0xff, 0xd8, 0xff, 0xe0], 200 * 1024)
const SIGNATURE = image([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a], 12 * 1024)

let me = null

function driverGet(path, name) {
  return http.get(`${API}${path}`, { headers: headers(me.token), tags: { name } })
}

function driverPost(path, body, name) {
  return http.post(`${API}${path}`, JSON.stringify(body), {
    headers: headers(me.token, { 'Content-Type': 'application/json' }),
    tags: { name },
  })
}

function refreshDay() {
  const response = driverGet('/api/v1/driver/routes/today', 'GET /driver/routes/today')
  check(response, { 'route downloaded': (r) => r.status === 200 })
  if (response.status === 200) {
    me.route = response.json('route')
  }
}

function sendActions(actions) {
  const response = driverPost('/api/v1/driver/actions:batch', { actions }, 'POST /driver/actions:batch')
  check(response, { 'actions accepted': (r) => r.status === 200 })
  if (response.status !== 200) {
    return
  }
  for (const result of response.json('results')) {
    if (result.result === 'REJECTED' || result.result === 'RETRY') {
      rejectedActions.add(1)
      console.warn(`${result.result} ${result.code}: ${result.message}`)
    }
  }
}

function action(kind, fields = {}) {
  return { clientActionId: uuidv4(), kind, deviceTime: new Date().toISOString(), routeId: me.route.id, ...fields }
}

function upload(content, type) {
  const id = uuidv4()
  const response = http.put(`${API}/api/v1/driver/files/${id}`, content, {
    headers: headers(me.token, { 'Content-Type': type }),
    tags: { name: 'PUT /driver/files' },
  })
  check(response, { 'file uploaded': (r) => r.status === 204 })
  return id
}

function nextStop() {
  return me.route.stops
    .filter((stop) => stop.status === 'PENDING' || stop.status === 'ARRIVED')
    .sort((a, b) => a.sequence - b.sequence)[0]
}

// Somewhere between the last place and the next stop, a little further along each time
function position() {
  const next = nextStop()
  const from = me.last || me.route.depot
  if (!next) {
    return from
  }
  const share = Math.min(1, (me.cycle % me.cyclesPerStop + 1) / me.cyclesPerStop)
  return {
    latitude: from.latitude + (next.point.latitude - from.latitude) * share,
    longitude: from.longitude + (next.point.longitude - from.longitude) * share,
  }
}

function sendPings() {
  const now = Date.now()
  const count = Math.max(1, Math.round(SYNC_SECONDS / 10))
  const here = position()
  const points = []
  for (let i = count - 1; i >= 0; i--) {
    points.push({
      recordedAt: new Date(now - i * 10_000).toISOString(),
      latitude: here.latitude + i * 0.0002,
      longitude: here.longitude,
      accuracy: 8,
      speed: 9.5,
      heading: 90,
      battery: 80,
    })
  }
  const response = driverPost('/api/v1/driver/locations:batch', { routeId: me.route.id, points },
    'POST /driver/locations:batch')
  if (check(response, { 'GPS accepted': (r) => r.status === 200 })) {
    gpsPoints.add(points.length)
  }
}

function deliverNextStop() {
  const stop = nextStop()
  if (!stop) {
    return
  }
  const photo = upload(PHOTO, 'image/jpeg')
  const signature = upload(SIGNATURE, 'image/png')
  const where = { stopId: stop.id, latitude: stop.point.latitude, longitude: stop.point.longitude }
  sendActions([
    action('ARRIVE', where),
    action('DELIVER', {
      ...where,
      receivedBy: 'Encargado de la tienda',
      orders: stop.orders.map((order) => ({ orderId: order.orderId, outcome: 'DELIVERED', reason: null })),
      photoIds: [photo],
      signatureId: signature,
      amountCollectedCents: stop.amountDueCents,
      paymentMethod: 'CASH',
      returnedContainers: 0,
    }),
  ])
  me.last = stop.point
  deliveries.add(1)
}

export function driver(data) {
  if (!me) {
    // __VU is numbered across both scenarios; every VU starts its first iteration at once, so the scenario's
    // iteration number gives each one its own driver
    me = { token: data.drivers[exec.scenario.iterationInTest % data.drivers.length].token, cycle: 0 }
    me.cyclesPerStop = Math.max(1, Math.round(STOP_MINUTES * 60 / SYNC_SECONDS))
    // Phones don't open the app on the same second
    sleep(Math.random() * SYNC_SECONDS)
    refreshDay()
    if (!me.route) {
      fail('a driver without a route: every truck should have one')
    }
    if (me.route.status !== 'IN_PROGRESS') {
      sendActions([action('START_ROUTE', { odometerKm: 48_200 })])
    }
  }
  const started = Date.now()
  me.cycle++
  if (me.cycle % me.cyclesPerStop === 0) {
    deliverNextStop()
  }
  sendPings()
  refreshDay()
  if (me.cycle % Math.max(1, Math.round(60 / SYNC_SECONDS)) === 0) {
    const etas = driverGet(`/api/v1/driver/routes/${me.route.id}/etas`, 'GET /driver/routes/etas')
    check(etas, { 'ETAs': (r) => r.status === 200 })
  }
  const spent = Date.now() - started
  cycleTime.add(spent)
  sleep(Math.max(0, SYNC_SECONDS - spent / 1000))
}

// ---- Dispatchers: Monitoreo refreshes the routes and the trucks on the map ----------------------------------------

// Access tokens last 15 minutes: each dispatcher signs in again every 10
let office = null

export function dispatcher(data) {
  if (!office || Date.now() - office.since > 10 * 60_000) {
    const { email } = data.dispatchers[exec.vu.idInTest % data.dispatchers.length]
    office = { token: signIn(email), since: Date.now() }
    if (!office.token) {
      fail(`${email} could not sign in`)
    }
  }
  const date = today()
  const get = (path, name) => ['GET', `${API}${path}`, null, { headers: headers(office.token), tags: { name } }]
  const responses = http.batch([
    get(`/api/v1/routes?date=${date}`, 'GET /routes'),
    get(`/api/v1/tracking/positions?date=${date}`, 'GET /tracking/positions'),
    get(`/api/v1/alerts?date=${date}`, 'GET /alerts'),
  ])
  check(responses[0], { 'routes listed': (r) => r.status === 200 })
  check(responses[1], { 'positions listed': (r) => r.status === 200 })
  check(responses[2], { 'alerts listed': (r) => r.status === 200 })
  sleep(10)
}
