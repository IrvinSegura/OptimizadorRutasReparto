// Where each app runs during the end-to-end tests. The API is the isolated load-test stack (loadtest/compose.yml);
// the three Vite servers use their own ports so they never clash with the ones used while developing (5173-5175)
export const API_URL = process.env.E2E_API_URL ?? 'http://localhost:8090'
export const PANEL_URL = 'http://localhost:4173'
export const DRIVER_URL = 'http://localhost:4174'
export const TRACKING_URL = 'http://localhost:4175'

/** The zone of the test organizations; "today" for the API and the browsers is the day in this zone. */
export const TIME_ZONE = 'America/Monterrey'
