// Loaded by the app's service worker (workbox importScripts): the map works without signal. Map files come from the
// phone first: the route's area saved when the route downloads (cache "map-route", see src/mapCache.ts) or what the
// driver already looked at (cache "map-tiles"). The style and the tile index try the network first, since they name
// the current tile version, and fall back to the saved copy

const MAP_HOST = 'tiles.openfreemap.org'
const BROWSED = 'map-tiles'
// What the driver looks at beyond the route's area; the oldest go first past this
const MAX_BROWSED = 3000

function isIndex(url) {
  return url.pathname.startsWith('/styles/') || url.pathname === '/planet'
}

async function trim() {
  const cache = await caches.open(BROWSED)
  const keys = await cache.keys()
  for (const key of keys.slice(0, Math.max(0, keys.length - MAX_BROWSED))) {
    await cache.delete(key)
  }
}

async function remember(request, response) {
  if (response.ok) {
    const cache = await caches.open(BROWSED)
    await cache.put(request, response.clone())
    if (Math.random() < 0.02) {
      await trim()
    }
  }
  return response
}

async function networkFirst(request) {
  try {
    return await remember(request, await fetch(request))
  } catch (error) {
    const saved = await caches.match(request)
    if (saved) {
      return saved
    }
    throw error
  }
}

async function savedFirst(request) {
  const saved = await caches.match(request)
  if (saved) {
    return saved
  }
  return remember(request, await fetch(request))
}

self.addEventListener('fetch', (event) => {
  const url = new URL(event.request.url)
  if (event.request.method !== 'GET' || url.hostname !== MAP_HOST) {
    return
  }
  event.respondWith(isIndex(url) ? networkFirst(event.request) : savedFirst(event.request))
})
