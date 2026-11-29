// Runs the demo seeds the way a developer does, against an API with an empty database (the CI's load-test stack):
// `npm run seed`, then `npm run seed:day` twice, and checks the day they leave behind. The second seed:day must
// recognize what the first one did; a race there (routes read before they were built) once broke it.
//   API_URL=http://localhost:8090 npm run seed:smoke
// Exits 1 when a seed fails or the day is not what the panel's screens need.

import { spawnSync } from 'node:child_process'
import { fileURLToPath } from 'node:url'

const API = process.env.API_URL ?? 'http://localhost:8090'
const ACCOUNT = { email: 'demo@planeador.test', password: 'rutas-de-prueba-2026' }
const HERE = fileURLToPath(new URL('.', import.meta.url))
// The demo organization works in Monterrey; the seeds take "today" from the machine's clock
const env = { ...process.env, API_URL: API, TZ: 'America/Monterrey' }

function run(script, ...args) {
  console.log(`\n$ node tools/seed/${script} ${args.join(' ')}`.trimEnd())
  const result = spawnSync(process.execPath, [HERE + script, ...args], { env, stdio: 'inherit' })
  if (result.status !== 0) {
    console.error(`\n${script} failed with exit code ${result.status}`)
    process.exit(1)
  }
}

async function call(token, path) {
  const response = await fetch(API + path, {
    headers: { Accept: 'application/json', ...(token ? { Authorization: `Bearer ${token}` } : {}) },
  })
  if (!response.ok) {
    throw new Error(`GET ${path}: ${response.status} ${await response.text()}`)
  }
  return response.json()
}

run('seed-demo.mjs')
run('seed-day.mjs')
run('seed-day.mjs')

const login = await fetch(`${API}/api/v1/auth/login`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
  body: JSON.stringify(ACCOUNT),
})
const { accessToken: token } = await login.json()
const date = new Intl.DateTimeFormat('en-CA', { timeZone: env.TZ }).format(new Date())
const routes = await call(token, `/api/v1/routes?date=${date}`)
const drivers = await call(token, '/api/v1/drivers')
const customers = await call(token, '/api/v1/customers?size=1')

const problems = []
if (customers.total === 0) problems.push('no customers')
if (drivers.length === 0) problems.push('no drivers')
if (routes.length === 0) problems.push(`no routes published on ${date}`)
// Running seed:day again must not publish the day twice
const plans = await call(token, `/api/v1/plans?date=${date}`)
if (plans.filter((plan) => plan.status === 'PUBLISHED').length > 1) problems.push('the day was published twice')

console.log(`\n${date}: ${routes.length} routes, ${drivers.length} drivers, ${customers.total} customers`)
if (problems.length > 0) {
  console.error(`Seed smoke test failed: ${problems.join('; ')}`)
  process.exit(1)
}
console.log('Seed smoke test passed')
