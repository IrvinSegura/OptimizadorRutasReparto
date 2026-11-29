// Dynamic security checks against a LOCAL stack: the isolated load-test one (loadtest/compose.yml, port 8090) with
// rate limiting on and webhooks barred from private networks, as in production:
//   LOADTEST_RATE_LIMIT=true LOADTEST_PRIVATE_WEBHOOKS=false loadtest/run.sh up
//   node security/checks.mjs                       (API_URL changes the address)
// It creates two organizations of its own and attacks one from the other: forged and tampered tokens, data of another
// organization, drivers and API keys outside their reach, SSRF through webhooks, oversized and malformed input, user
// enumeration, brute force, CORS and headers. Prints one line per check and exits 1 if any fails.
// Never point it at a shared or production server: it registers accounts and hammers the sign-in limits.

import { createHmac, randomUUID } from 'node:crypto'

const API = process.env.API_URL ?? 'http://localhost:8090'
const PASSWORD = 'seguridad-de-prueba-2026'
const PIN = '4826'
const RUN = Date.now().toString(36)
let failures = 0
const findings = []

function report(ok, name, detail = '') {
  console.log(`${ok ? 'ok  ' : 'FAIL'}  ${name}${detail ? `  (${detail})` : ''}`)
  if (!ok) {
    failures++
    findings.push(`${name}${detail ? `: ${detail}` : ''}`)
  }
}

async function request(method, path, { token, apiKey, body, headers = {}, raw } = {}) {
  const all = { Accept: 'application/json', ...headers }
  if (token) all.Authorization = `Bearer ${token}`
  if (apiKey) all['X-Api-Key'] = apiKey
  let payload
  if (raw !== undefined) {
    payload = raw
  } else if (body instanceof FormData) {
    payload = body
  } else if (body !== undefined) {
    all['Content-Type'] = 'application/json'
    payload = JSON.stringify(body)
  }
  const response = await fetch(API + path, { method, headers: all, body: payload, redirect: 'manual' })
  const text = await response.text()
  let json = null
  try {
    json = text ? JSON.parse(text) : null
  } catch {
    // not JSON
  }
  return { status: response.status, headers: response.headers, text, json }
}

async function must(method, path, options) {
  const response = await request(method, path, options)
  if (response.status >= 300) {
    throw new Error(`setup ${method} ${path}: ${response.status} ${response.text}`)
  }
  return response.json
}

function today() {
  return new Date(Date.now() - 6 * 3600_000).toISOString().slice(0, 10)
}

function csvForm(name, content) {
  const form = new FormData()
  form.append('file', new Blob([content], { type: 'text/csv' }), name)
  return form
}

// ---- Setup: two organizations with a published day each ----------------------------------------------------------

async function organization(label) {
  const email = `seguridad-${label}-${RUN}@seguridad.test`
  const { accessToken: token } = await must('POST', '/api/v1/auth/register', {
    body: { email, password: PASSWORD, displayName: 'Dueño', organizationName: `Seguridad ${label}`,
      timeZone: 'America/Monterrey', acceptTerms: true },
  })
  const depot = await must('POST', '/api/v1/depots', { token, body: { name: 'CEDIS', address: 'Apodaca',
    latitude: 25.7781, longitude: -100.188, loadingOpens: '05:00', loadingCloses: '10:00' } })
  const drivers = []
  for (let i = 1; i <= 2; i++) {
    const vehicle = await must('POST', '/api/v1/vehicles', { token, body: { name: `Camión ${i}`,
      plate: `SEG-${label}-${i}-${RUN}`.slice(0, 15), type: 'TRUCK_3_5T', capacity: [1_500_000, i === 1 ? 100 : 1],
      skills: [], depotId: depot.id, status: 'ACTIVE' } })
    drivers.push((await must('POST', '/api/v1/drivers', { token, body: { fullName: `Chofer ${i}`,
      phone: `+52 81 5552 000${i}`, licenseNumber: `SEG-${label}-${i}-${RUN}`, licenseExpiresOn: '2030-12-31',
      defaultVehicleId: vehicle.id, maxWorkMinutes: 600,
      shifts: Object.fromEntries(['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY']
        .map((day) => [day, { starts: '06:00', ends: '20:00' }])) } })).id)
  }
  await must('POST', '/api/v1/customers/import', { token, body: csvForm('c.csv',
    'codigo,nombre,direccion,ciudad,latitud,longitud,minutos_servicio,ventanas,dias\n'
    + 'S-1,Tienda Uno,Av. Uno 1,Monterrey,25.68,-100.31,5,,todos\n'
    + 'S-2,Tienda Dos,Av. Dos 2,Monterrey,25.70,-100.33,5,,todos\n') })
  await must('POST', `/api/v1/orders/import?serviceDate=${today()}`, { token, body: csvForm('p.csv',
    `referencia,cliente,peso_kg,cajas,cobro\nSEG-${label}-1,S-1,10,5,100.00\nSEG-${label}-2,S-2,10,5,100.00\n`) })
  const plan = await must('POST', '/api/v1/plans', { token, body: { serviceDate: today(), name: 'Seguridad',
    timeLimitSeconds: 5 } })
  const planId = plan.summary?.id ?? plan.id
  await must('POST', `/api/v1/plans/${planId}/solve`, { token })
  // A backend that just started compiles the solver on its first job: give it time
  for (let i = 0; ; i++) {
    await new Promise((resolve) => setTimeout(resolve, 1000))
    const summary = (await must('GET', `/api/v1/plans?date=${today()}`, { token })).find((s) => s.id === planId)
    if (summary.finished && summary.status !== 'SOLVING') break
    if (i === 180) throw new Error(`setup: the plan of ${label} did not finish in 3 minutes: ${JSON.stringify(summary)}`)
  }
  await must('POST', `/api/v1/plans/${planId}/publish`, { token })
  // dispatch builds the routes from the publish event, a moment after the answer
  let routes = []
  for (let i = 0; i < 30 && routes.length === 0; i++) {
    await new Promise((resolve) => setTimeout(resolve, 1000))
    routes = await must('GET', `/api/v1/routes?date=${today()}`, { token })
  }
  if (routes.length === 0) {
    const summary = (await must('GET', `/api/v1/plans?date=${today()}`, { token })).find((s) => s.id === planId)
    throw new Error(`setup: the published plan of ${label} has no routes: ${JSON.stringify(summary)}`)
  }
  const detail = await must('GET', `/api/v1/routes/${routes[0].id}`, { token })
  const route = { ...detail, id: detail.summary.id }
  const orders = (await must('GET', `/api/v1/orders?date=${today()}&size=10`, { token })).items
  const customers = (await must('GET', '/api/v1/customers?size=10', { token })).items
  const phones = []
  for (const driverId of drivers) {
    const link = await must('POST', `/api/v1/drivers/${driverId}/devices/activation`, { token })
    phones.push((await must('POST', '/api/v1/auth/driver/activation', {
      body: { token: link.token, pin: PIN, deviceName: 'Teléfono de pruebas' } })).accessToken)
  }
  // Which phone drives the published route (the second truck carries one box and may get none)
  const driving = []
  for (const phone of phones) {
    driving.push((await must('GET', '/api/v1/driver/routes/today', { token: phone })).route)
  }
  const withRoute = driving.findIndex((found) => found)
  return { label, email, token, planId, route, orders, customers, drivers, phones, driving, withRoute }
}

// ---- Checks -------------------------------------------------------------------------------------------------------

function base64url(value) {
  return Buffer.from(typeof value === 'string' ? value : JSON.stringify(value)).toString('base64url')
}

async function tokens(a) {
  const [header, payload] = a.token.split('.')
  const claims = JSON.parse(Buffer.from(payload, 'base64url').toString())
  const none = `${base64url({ alg: 'none', typ: 'JWT' })}.${payload}.`
  report((await request('GET', '/api/v1/orders', { token: none })).status === 401, 'JWT with alg none is refused')
  const escalated = { ...claims, roles: ['OWNER', 'ADMIN'], exp: claims.exp + 86_400 }
  const tampered = `${header}.${base64url(escalated)}.${a.token.split('.')[2]}`
  report((await request('GET', '/api/v1/orders', { token: tampered })).status === 401,
    'JWT with edited claims and the old signature is refused')
  const hs = `${base64url({ alg: 'HS256', typ: 'JWT' })}.${payload}`
  const confused = `${hs}.${createHmac('sha256', 'secret').update(hs).digest('base64url')}`
  report((await request('GET', '/api/v1/orders', { token: confused })).status === 401,
    'JWT signed with HS256 (algorithm confusion) is refused')
  report((await request('GET', '/api/v1/orders')).status === 401, 'No token: 401')
  report((await request('GET', '/api/v1/orders', { token: 'garbage' })).status === 401, 'Malformed token: 401')
}

async function tenantIsolation(a, b) {
  const checks = [
    ['GET', `/api/v1/orders/${a.orders[0].id}`, 'order'],
    ['GET', `/api/v1/customers/${a.customers[0].id}`, 'customer'],
    ['GET', `/api/v1/plans/${a.planId}`, 'plan'],
    ['GET', `/api/v1/routes/${a.route.id}`, 'route'],
    ['GET', `/api/v1/tracking/routes/${a.route.id}`, 'route tracking'],
    ['GET', `/api/v1/stops/${a.route.stops[0].id}/proof`, 'proof of delivery'],
    ['GET', `/api/v1/plans/${a.planId}/route-sheets.pdf`, 'route sheets PDF', undefined, '*/*'],
    ['GET', `/api/v1/drivers/${a.drivers[0]}/devices`, "driver's phones"],
    ['POST', `/api/v1/orders/${a.orders[0].id}/cancel`, 'cancel order', { reason: 'x' }],
    ['POST', `/api/v1/stops/${a.route.stops[0].id}/cancel`, 'cancel stop', { reason: 'x' }],
    ['POST', `/api/v1/plans/${a.planId}/unpublish`, 'unpublish plan'],
    ['DELETE', `/api/v1/drivers/${a.drivers[0]}`, 'archive driver'],
    ['POST', `/api/v1/drivers/${a.drivers[0]}/devices/activation`, 'activation link for a driver'],
  ]
  for (const [method, path, what, body, accept] of checks) {
    const response = await request(method, path, { token: b.token, body,
      headers: accept ? { Accept: accept } : {} })
    report([403, 404].includes(response.status), `Organization B cannot reach A's ${what}`,
      `${method} → ${response.status} ${response.json?.code ?? ''}`.trim())
  }
  const listed = await request('GET', `/api/v1/orders?date=${today()}&size=50`, { token: b.token })
  const leaked = (listed.json?.items ?? []).some((order) => a.orders.some((mine) => mine.id === order.id))
  report(listed.status === 200 && !leaked, "B's order list holds none of A's orders")
  // The tracking events stream of A's day, read with B's token, must not carry A's trucks
  const positions = await request('GET', `/api/v1/tracking/positions?date=${today()}`, { token: b.token })
  report(!positions.text.includes(a.route.id), "B's live positions don't include A's routes")
}

async function drivers(a, b) {
  const phone = a.phones[a.withRoute]
  for (const path of ['/api/v1/orders', '/api/v1/organization', '/api/v1/customers', `/api/v1/routes?date=${today()}`]) {
    const response = await request('GET', path, { token: phone })
    report(response.status === 403, `A driver cannot use ${path.split('?')[0]}`, String(response.status))
  }
  const other = a.phones[1 - a.withRoute]
  const action = (routeId) => ({ actions: [{ clientActionId: randomUUID(), kind: 'START_ROUTE',
    deviceTime: new Date().toISOString(), routeId }] })
  const foreign = await request('POST', '/api/v1/driver/actions:batch', { token: other, body: action(a.route.id) })
  const result = foreign.json?.results?.[0]?.result
  report(foreign.status === 404 || result === 'REJECTED', "A driver cannot act on another driver's route",
    `${foreign.status} ${result ?? ''}`)
  const crossOrg = await request('POST', '/api/v1/driver/actions:batch', { token: b.phones[0], body: action(a.route.id) })
  const crossResult = crossOrg.json?.results?.[0]?.result
  report(crossOrg.status === 404 || crossResult === 'REJECTED', "A driver of B cannot act on A's route",
    `${crossOrg.status} ${crossResult ?? ''}`)
  const gps = await request('POST', '/api/v1/driver/locations:batch', { token: other, body: { routeId: a.route.id,
    points: [{ recordedAt: new Date().toISOString(), latitude: 25.7, longitude: -100.3 }] } })
  report(gps.status >= 400, "A driver cannot send GPS for another driver's route", String(gps.status))

  const text = await request('PUT', `/api/v1/driver/files/${randomUUID()}`, { token: phone,
    headers: { 'Content-Type': 'image/png' }, raw: '<script>alert(1)</script>' })
  report([400, 422].includes(text.status), 'An upload that is not an image is refused', String(text.status))
  const svg = await request('PUT', `/api/v1/driver/files/${randomUUID()}`, { token: phone,
    headers: { 'Content-Type': 'image/svg+xml' }, raw: '<svg xmlns="http://www.w3.org/2000/svg"><script>1</script></svg>' })
  report([400, 422].includes(svg.status), 'An SVG upload is refused', String(svg.status))
  const big = await request('PUT', `/api/v1/driver/files/${randomUUID()}`, { token: phone,
    headers: { 'Content-Type': 'image/jpeg' }, raw: Buffer.concat([Buffer.from([0xff, 0xd8, 0xff]), Buffer.alloc(5 * 1024 * 1024)]) })
  report([400, 413, 422].includes(big.status), 'A file over 4 MB is refused', String(big.status))
  const fileId = randomUUID()
  await request('PUT', `/api/v1/driver/files/${fileId}`, { token: phone, headers: { 'Content-Type': 'image/png' },
    raw: Buffer.from('89504e470d0a1a0a0000', 'hex') })
  // Another organization's driver writes under its own organization's prefix, so only a colleague could collide
  const taken = await request('PUT', `/api/v1/driver/files/${fileId}`, { token: other,
    headers: { 'Content-Type': 'image/png' }, raw: Buffer.from('89504e470d0a1a0a0000', 'hex') })
  report(taken.status === 409 || taken.status === 400, "Another driver cannot claim an existing file id",
    String(taken.status))

  const points = Array.from({ length: 501 }, () => ({ recordedAt: new Date().toISOString(), latitude: 25.7, longitude: -100.3 }))
  const flood = await request('POST', '/api/v1/driver/locations:batch', { token: phone,
    body: { routeId: a.route.id, points } })
  report([400, 422].includes(flood.status), 'A GPS batch over 500 points is refused', String(flood.status))
  const insane = await request('POST', '/api/v1/driver/locations:batch', { token: phone, body: { routeId: a.route.id,
    points: [{ recordedAt: new Date().toISOString(), latitude: 999, longitude: -100.3 }] } })
  report([400, 422].includes(insane.status), 'A latitude out of range is refused', String(insane.status))

  // A revoked phone stops working at once, even with an unexpired token
  const devices = await must('GET', `/api/v1/drivers/${a.drivers[1 - a.withRoute]}/devices`, { token: a.token })
  await must('DELETE', `/api/v1/drivers/${a.drivers[1 - a.withRoute]}/devices/${devices[0].id}`, { token: a.token })
  const revoked = await request('GET', '/api/v1/driver/routes/today', { token: other })
  report(revoked.status === 401 || revoked.status === 403, "A revoked phone's token stops working",
    String(revoked.status))
}

async function apiKeys(a, b) {
  const issued = await must('POST', '/api/v1/integrations/api-keys', { token: a.token,
    body: { name: 'Solo lectura', scopes: ['orders:read'] } })
  const key = issued.key
  report((await request('GET', `/api/v1/orders?date=${today()}`, { apiKey: key })).status === 200,
    'A read-only key lists orders')
  const write = await request('POST', `/api/v1/orders/${a.orders[0].id}/cancel`, { apiKey: key, body: { reason: 'x' } })
  report(write.status === 403, 'A read-only key cannot cancel an order', String(write.status))
  for (const path of ['/api/v1/customers', '/api/v1/organization', '/api/v1/integrations/api-keys',
    `/api/v1/routes?date=${today()}`]) {
    const response = await request('GET', path, { apiKey: key })
    report(response.status === 403, `An orders:read key cannot use ${path.split('?')[0]}`, String(response.status))
  }
  const foreign = await request('GET', `/api/v1/orders/${b.orders[0].id}`, { apiKey: key })
  report(foreign.status === 404, "A key of A cannot read B's order", String(foreign.status))
  const both = await request('GET', `/api/v1/orders?date=${today()}`, { apiKey: key, token: b.token })
  report(both.status === 401, 'A request with both a key and a token is refused', String(both.status))
  report((await request('GET', '/api/v1/orders', { apiKey: `${key}x` })).status === 401, 'A wrong key is refused')
  const listed = await must('GET', '/api/v1/integrations/api-keys', { token: a.token })
  report(!JSON.stringify(listed).includes(key), 'Listing keys never shows the key again')
  await must('DELETE', `/api/v1/integrations/api-keys/${issued.apiKey.id}`, { token: a.token })
  report((await request('GET', '/api/v1/orders', { apiKey: key })).status === 401, 'A revoked key stops working')
}

async function webhooks(a) {
  const targets = ['http://127.0.0.1:8080/x', 'http://169.254.169.254/latest/meta-data/', 'http://10.0.0.1/',
    'http://[::1]:8080/', 'http://backend:8080/api/v1/auth/me', 'http://localtest.me:8080/', 'http://0.0.0.0:8080/']
  for (const url of targets) {
    const created = await request('POST', '/api/v1/integrations/webhooks', { token: a.token,
      body: { url, events: ['order.delivered'] } })
    if (created.status >= 400) {
      report(true, `Webhook to ${url} refused when created`, String(created.status))
      continue
    }
    const id = created.json.webhook.id
    await request('POST', `/api/v1/integrations/webhooks/${id}/test`, { token: a.token })
    await new Promise((resolve) => setTimeout(resolve, 1500))
    const deliveries = await must('GET', `/api/v1/integrations/webhooks/${id}/deliveries`, { token: a.token })
    const delivery = (deliveries.items ?? deliveries)[0]
    report(delivery && delivery.responseStatus == null && /private network|Unknown host/i.test(delivery.lastError ?? ''),
      `Webhook to ${url} never reaches it`, delivery ? `${delivery.status}: ${delivery.lastError}` : 'no delivery')
    await request('DELETE', `/api/v1/integrations/webhooks/${id}`, { token: a.token })
  }
  for (const url of ['file:///etc/passwd', 'gopher://127.0.0.1:6379/_x', 'ftp://example.com/']) {
    const created = await request('POST', '/api/v1/integrations/webhooks', { token: a.token,
      body: { url, events: ['order.delivered'] } })
    report([400, 422].includes(created.status), `Webhook with scheme ${url.split(':')[0]} refused`, String(created.status))
  }
}

async function input(a) {
  for (const q of ["' OR 1=1 --", "'; DROP TABLE orders; --", '%', '\\', '"><script>alert(1)</script>']) {
    const response = await request('GET', `/api/v1/customers?q=${encodeURIComponent(q)}`, { token: a.token })
    report(response.status === 200 && (response.json?.total ?? 0) === 0, `Customer search treats ${JSON.stringify(q)} as text`,
      `${response.status}, ${response.json?.total} found`)
  }
  const status = await request('GET', `/api/v1/orders?date=${today()}&status=${encodeURIComponent("PENDING' --")}`,
    { token: a.token })
  report([400, 422].includes(status.status), 'An unknown order status is a 400, not a 500', String(status.status))
  const date = await request('GET', '/api/v1/orders?date=2026-13-45', { token: a.token })
  report([400, 422].includes(date.status), 'An invalid date is a 400', String(date.status))
  const huge = await request('POST', '/api/v1/depots', { token: a.token, body: { name: 'x'.repeat(5_000_000),
    address: 'y', latitude: 25.7, longitude: -100.3, loadingOpens: '05:00', loadingCloses: '09:00' } })
  report([400, 413, 422].includes(huge.status), 'A 5 MB JSON field is refused', String(huge.status))
  const broken = await request('POST', '/api/v1/depots', { token: a.token, headers: { 'Content-Type': 'application/json' },
    raw: '{"name": ' })
  report(broken.status === 400 && !/Exception|at com\.|org\.spring/.test(broken.text),
    'Malformed JSON is a 400 without a stack trace', String(broken.status))
  const formula = await request('POST', '/api/v1/customers/import?dryRun=true', { token: a.token, body: csvForm('f.csv',
    'codigo,nombre,direccion,ciudad,latitud,longitud,minutos_servicio,ventanas,dias\n'
    + '=cmd|calc!A1,=HYPERLINK("http://evil"),Av,Monterrey,25.68,-100.31,5,,todos\n') })
  report(formula.status < 500, 'A CSV with spreadsheet formulas does not break the import', String(formula.status))
}

async function accounts(a) {
  const wrong = await request('POST', '/api/v1/auth/login', { body: { email: a.email, password: 'no-es-la-buena-123' } })
  const unknown = await request('POST', '/api/v1/auth/login', { body: { email: `nadie-${RUN}@seguridad.test`,
    password: 'no-es-la-buena-123' } })
  report(wrong.status === unknown.status && wrong.json?.code === unknown.json?.code && wrong.json?.detail === unknown.json?.detail,
    'Sign-in does not reveal which emails exist', `${wrong.status}/${unknown.status}`)
  const resetKnown = await request('POST', '/api/v1/auth/password-reset', { body: { email: a.email } })
  const resetUnknown = await request('POST', '/api/v1/auth/password-reset', { body: { email: `nadie-${RUN}@seguridad.test` } })
  report(resetKnown.status === resetUnknown.status && resetKnown.text === resetUnknown.text,
    'Password reset does not reveal which emails exist', `${resetKnown.status}/${resetUnknown.status}`)
  const again = await request('POST', '/api/v1/auth/register', { body: { email: a.email, password: PASSWORD,
    displayName: 'x', organizationName: 'x', timeZone: 'America/Monterrey', acceptTerms: true } })
  report([400, 409, 422].includes(again.status), 'Registering an existing email is refused', String(again.status))
  const weak = await request('POST', '/api/v1/auth/register', { body: { email: `debil-${RUN}@seguridad.test`,
    password: '12345678', displayName: 'x', organizationName: 'x', timeZone: 'America/Monterrey', acceptTerms: true } })
  report([400, 422].includes(weak.status), 'A weak password is refused', String(weak.status))

  const login = await request('POST', '/api/v1/auth/login', { body: { email: a.email, password: PASSWORD } })
  const cookie = login.headers.get('set-cookie') ?? ''
  report(/HttpOnly/i.test(cookie) && /SameSite=Strict/i.test(cookie), 'Refresh cookie is HttpOnly and SameSite=Strict',
    cookie.replace(/=[^;]+;/, '=…;'))
  const refresh = await request('POST', '/api/v1/auth/refresh', { headers: { Cookie: cookie.split(';')[0] } })
  report(refresh.status >= 400, 'Refresh without the CSRF header is refused', String(refresh.status))
}

// After five wrong passwords a real account locks; an unknown email must answer exactly the same, or the lock tells
// which emails are registered
async function lockoutEnumeration() {
  const email = `bloqueo-${RUN}@seguridad.test`
  await must('POST', '/api/v1/auth/register', { body: { email, password: PASSWORD, displayName: 'x',
    organizationName: 'Bloqueo', timeZone: 'America/Monterrey', acceptTerms: true } })
  const unknown = `no-existe-${RUN}@seguridad.test`
  const answers = { real: [], unknown: [] }
  for (let i = 0; i < 6; i++) {
    answers.real.push((await request('POST', '/api/v1/auth/login', { body: { email, password: `mal-${i}-xxxxxxxx` } })).json?.code)
    answers.unknown.push((await request('POST', '/api/v1/auth/login', { body: { email: unknown, password: `mal-${i}-xxxxxxxx` } })).json?.code)
  }
  report(JSON.stringify(answers.real) === JSON.stringify(answers.unknown),
    'Account lockout does not reveal which emails exist', `real ${answers.real.at(-1)}, unknown ${answers.unknown.at(-1)}`)
}

// The sign-in limit is 20 a minute per address: wait for the bucket to refill so one section's attempts don't
// turn into another's 429s
async function refillSignInLimit() {
  console.log('(waiting 60 s for the sign-in rate limit to refill)')
  await new Promise((resolve) => setTimeout(resolve, 60_000))
}

async function limits(a) {
  let limited = 0
  for (let i = 0; i < 25; i++) {
    const response = await request('POST', '/api/v1/auth/login', { body: { email: a.email, password: `intento-${i}-xxxxxx` } })
    if (response.status === 429) {
      limited = i + 1
      report(Boolean(response.headers.get('retry-after')), '429 says when to retry', response.headers.get('retry-after') ?? '')
      break
    }
  }
  report(limited > 0 && limited <= 21, 'Password guessing is cut off by the rate limit', limited ? `429 at attempt ${limited}` : 'never')
  let tracking = 0
  for (let i = 0; i < 130; i++) {
    const response = await request('GET', `/api/v1/public/track/${randomUUID().replaceAll('-', '')}`)
    if (response.status === 429) {
      tracking = i + 1
      break
    }
    if (response.status !== 404) {
      report(false, 'Unknown tracking links are 404', String(response.status))
      break
    }
  }
  report(tracking > 0, 'Guessing tracking links is rate limited', tracking ? `429 at request ${tracking}` : 'never')
}

async function transport(a) {
  const preflight = await fetch(`${API}/api/v1/orders`, { method: 'OPTIONS', headers: { Origin: 'https://evil.example',
    'Access-Control-Request-Method': 'GET', 'Access-Control-Request-Headers': 'authorization' } })
  report(!preflight.headers.get('access-control-allow-origin'), 'CORS refuses a foreign origin',
    preflight.headers.get('access-control-allow-origin') ?? 'no allow-origin')
  const response = await request('GET', '/api/v1/organization', { token: a.token })
  report(response.headers.get('x-content-type-options') === 'nosniff', 'API sends X-Content-Type-Options: nosniff')
  report(/default-src 'none'/.test(response.headers.get('content-security-policy') ?? ''), "API sends CSP default-src 'none'")
  report(!/\d/.test(response.headers.get('server') ?? ''), 'No server version in the headers', response.headers.get('server') ?? 'none')
  report(/no-store|no-cache|private/.test(response.headers.get('cache-control') ?? ''), 'Private API answers are not cached',
    response.headers.get('cache-control') ?? 'none')
  for (const path of ['/actuator/env', '/actuator/heapdump', '/actuator/modulith']) {
    const actuator = await request('GET', path, { token: a.token, headers: { Accept: '*/*' } })
    report([401, 403, 404].includes(actuator.status), `${path} is closed on the public port`, String(actuator.status))
  }
  // The dev profile (this stack) has no separate management port, so the metrics stay open for the local Prometheus;
  // prod serves them on 8081 only and Caddy never passes /actuator on (deploy/scripts/smoke-test.sh checks it)
  const metrics = await request('GET', '/actuator/prometheus', { headers: { Accept: '*/*' } })
  console.log(`note  /actuator/prometheus answers ${metrics.status} on this dev stack; prod refuses it on the public port`)
  const notFound = await request('GET', '/api/v1/does-not-exist', { token: a.token })
  report(!/Exception|at com\.|org\.spring|Whitelabel/.test(notFound.text), 'Errors carry no stack trace or framework page')
}

// ---- Run ----------------------------------------------------------------------------------------------------------

const reachable = await fetch(`${API}/api/v1/auth/me`).then((r) => r.status).catch(() => 0)
if (reachable !== 401) {
  console.error(`No API at ${API}: start the load-test stack first (see the top of this file)`)
  process.exit(2)
}
console.log(`Setting up two organizations on ${API}…`)
const a = await organization('A')
const b = await organization('B')
if (a.withRoute < 0 || b.withRoute < 0) {
  console.error('A published plan left every driver without a route; nothing to test against')
  process.exit(2)
}
for (const [name, check] of [['Tokens', () => tokens(a)], ['Organizations', () => tenantIsolation(a, b)],
  ['Drivers', () => drivers(a, b)], ['API keys', () => apiKeys(a, b)], ['Webhooks (SSRF)', () => webhooks(a)],
  ['Input', () => input(a)], ['Transport', () => transport(a)],
  ['Accounts', async () => { await refillSignInLimit(); await accounts(a) }],
  ['Lockout', async () => { await refillSignInLimit(); await lockoutEnumeration() }],
  ['Rate limits', async () => { await refillSignInLimit(); await limits(a) }]]) {
  console.log(`\n# ${name}`)
  await check()
}
console.log(failures ? `\n${failures} checks failed:\n- ${findings.join('\n- ')}` : '\nEvery check passed')
process.exit(failures ? 1 : 0)
