// Twenty distributors press «Optimizar» at the same moment, each with the day of the acceptance test (300 orders,
// 15 trucks), while their offices keep using the panel. Measures how long each one waits for its plan, whether every
// plan comes out without broken rules, and whether the API stays responsive while the solvers take the CPU.
//
// Optimizations run one per organization at a time and, across organizations, as many at once as
// routeplanner.planning.parallel-solvers allows (AUTO: half the cores); the rest wait in line.
import http from 'k6/http'
import exec from 'k6/execution'
import { check, fail, sleep } from 'k6'
import { Rate, Trend } from 'k6/metrics'
import { API, createOrganization, headers, newScenario, scenarioSummary, today } from './lib/api.js'

const ORGS = Number(__ENV.ORGS || 20)
const ORDERS = Number(__ENV.ORDERS || 300)
const TRUCKS = Number(__ENV.TRUCKS || 15)
const TIME_LIMIT = Number(__ENV.TIME_LIMIT || 30)

const firstPlan = new Trend('solve_first_plan', true)
const finished = new Trend('solve_finished', true)
const feasible = new Rate('solve_feasible')
const assigned = new Rate('solve_all_assigned')

export const options = {
  setupTimeout: '20m',
  scenarios: {
    solves: {
      executor: 'per-vu-iterations',
      exec: 'solve',
      vus: ORGS,
      iterations: 1,
      maxDuration: '30m',
    },
    // The panel keeps answering while the optimizations run: order lists and the scenarios of the day
    office: {
      executor: 'constant-arrival-rate',
      exec: 'office',
      rate: 10,
      timeUnit: '1s',
      duration: __ENV.OFFICE_DURATION || '3m',
      preAllocatedVUs: 20,
      maxVUs: 60,
    },
  },
  thresholds: {
    solve_feasible: ['rate==1'],
    solve_all_assigned: ['rate==1'],
    'http_req_duration{name:GET /orders}': ['p(95)<500'],
    'http_req_failed{scenario:office}': ['rate<0.01'],
  },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'max'],
}

export function setup() {
  const started = Date.now()
  const organizations = []
  for (let i = 0; i < ORGS; i++) {
    const org = createOrganization({
      name: `Distribuidora Optimiza ${i + 1}`,
      trucks: TRUCKS,
      orders: ORDERS,
      // Room for 30 boxes more than the average route needs, as in the acceptance test's day
      truckBoxes: Math.ceil(ORDERS / TRUCKS) * 10 + 30,
      seed: 2000 + i,
    })
    organizations.push({ name: org.name, token: org.token })
  }
  console.log(`${ORGS} organizations with ${ORDERS} orders each, ready in ${Math.round((Date.now() - started) / 1000)} s`)
  return { organizations }
}

export function solve(data) {
  // __VU counts the office scenario's VUs too; the scenario's own iteration number is one per organization
  const org = data.organizations[exec.scenario.iterationInTest % data.organizations.length]
  const id = newScenario(org.token, TIME_LIMIT)
  const pressed = Date.now()
  const response = http.post(`${API}/api/v1/plans/${id}/solve`, null, {
    headers: headers(org.token),
    tags: { name: 'POST /plans/solve' },
  })
  if (!check(response, { 'optimization accepted': (r) => r.status === 202 })) {
    fail(`${org.name}: ${response.status} ${response.body}`)
  }
  let seenPlan = false
  for (;;) {
    sleep(1)
    const summary = scenarioSummary(org.token, id, { name: 'GET /plans' })
    if (!summary) {
      continue
    }
    if (!seenPlan && summary.score) {
      seenPlan = true
      firstPlan.add(Date.now() - pressed)
    }
    if (summary.finished && summary.status !== 'SOLVING') {
      finished.add(Date.now() - pressed)
      feasible.add(summary.feasible)
      assigned.add(summary.kpis.unassignedOrders === 0)
      console.log(`${org.name}: ${Math.round((Date.now() - pressed) / 1000)} s, ${summary.score}, `
        + `${summary.kpis.vehiclesUsed} trucks, ${summary.kpis.unassignedOrders} unassigned`)
      return
    }
  }
}

export function office(data) {
  const org = data.organizations[Math.floor(Math.random() * data.organizations.length)]
  const response = http.get(`${API}/api/v1/orders?date=${today()}&size=50`, {
    headers: headers(org.token),
    tags: { name: 'GET /orders' },
  })
  // Tokens from setup last 15 minutes, longer than the office scenario; a stale one would show up here as a 401
  check(response, { 'orders listed': (r) => r.status === 200 })
}
