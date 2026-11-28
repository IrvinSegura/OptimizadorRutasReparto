// Loaded by the app's service worker (workbox importScripts): the notices the server sends when the office changes
// the route. They show even with the phone locked or the app closed; tapping one opens the app

self.addEventListener('push', (event) => {
  let notice = {}
  try {
    notice = event.data ? event.data.json() : {}
  } catch {
    notice = { body: event.data ? event.data.text() : '' }
  }
  const show = self.registration.showNotification(notice.title || 'Mi ruta', {
    body: notice.body || 'Hay cambios en tu ruta',
    // A newer notice about the same thing replaces the older one instead of piling up
    tag: notice.tag || 'route',
    renotify: true,
    icon: '/icon.svg',
    badge: '/icon.svg',
    vibrate: [200, 100, 200],
  })
  // An open app downloads the route at once instead of at its next round
  const tell = self.clients
    .matchAll({ type: 'window', includeUncontrolled: true })
    .then((windows) => windows.forEach((client) => client.postMessage({ type: 'route-changed' })))
  event.waitUntil(Promise.all([show, tell]))
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  // A message from the office opens its conversation; any other notice, the route
  const tag = event.notification.tag || ''
  const incidentId = tag.startsWith('incident-') ? tag.slice('incident-'.length) : null
  const chat = tag === 'chat'
  event.waitUntil(
    self.clients.matchAll({ type: 'window', includeUncontrolled: true }).then((windows) => {
      const open = windows.find((client) => 'focus' in client)
      if (!open) {
        return self.clients.openWindow(
          incidentId ? `/?incidente=${encodeURIComponent(incidentId)}` : chat ? '/?chat' : '/',
        )
      }
      if (incidentId) {
        open.postMessage({ type: 'open-incident', incidentId })
      } else if (chat) {
        open.postMessage({ type: 'open-chat' })
      }
      return open.focus()
    }),
  )
})
