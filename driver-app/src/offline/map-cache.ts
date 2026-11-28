import { db, savedMap } from './db'
import type { DriverRoute } from '../api/types'

// The route's map saved on the phone while there is signal, so the map still shows in places without it. The
// service worker (public/map-sw.js) serves these files before going to the network

export const MAP_STYLE = 'https://tiles.openfreemap.org/styles/liberty'
const CACHE = 'map-route'
// Streets readable from the whole city down to the block; deeper zooms reuse zoom 14, the tiles' most detailed one
const MIN_ZOOM = 9
const MAX_ZOOM = 14
// About 15 MB at most: zoom levels are dropped from the top if the area is too large
const MAX_TILES = 900
// Room around the stops, in degrees (about 2 km)
const MARGIN = 0.02
// Latin letters, accents and ñ: enough for Spanish street names
const GLYPH_RANGES = ['0-255']
const PARALLEL = 6

export interface Area {
  west: number
  south: number
  east: number
  north: number
}

export function routeArea(route: DriverRoute): Area {
  const points = [route.depot, ...(route.returnDepot ? [route.returnDepot] : []), ...route.stops.map((stop) => stop.point)]
  const lats = points.map((point) => point.latitude)
  const lons = points.map((point) => point.longitude)
  return {
    west: Math.min(...lons) - MARGIN,
    south: Math.min(...lats) - MARGIN,
    east: Math.max(...lons) + MARGIN,
    north: Math.max(...lats) + MARGIN,
  }
}

function tileX(lon: number, zoom: number): number {
  return Math.floor(((lon + 180) / 360) * 2 ** zoom)
}

function tileY(lat: number, zoom: number): number {
  const rad = (lat * Math.PI) / 180
  return Math.floor(((1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2) * 2 ** zoom)
}

/**
 * The tiles ("z/x/y") covering the area, from the widest zoom down, stopping before a zoom that would pass the limit.
 */
export function tilesFor(area: Area, minZoom = MIN_ZOOM, maxZoom = MAX_ZOOM, limit = MAX_TILES): string[] {
  const tiles: string[] = []
  for (let zoom = minZoom; zoom <= maxZoom; zoom++) {
    const [x0, x1] = [tileX(area.west, zoom), tileX(area.east, zoom)]
    const [y0, y1] = [tileY(area.north, zoom), tileY(area.south, zoom)]
    const level: string[] = []
    for (let x = x0; x <= x1; x++) {
      for (let y = y0; y <= y1; y++) {
        level.push(`${zoom}/${x}/${y}`)
      }
    }
    if (tiles.length + level.length > limit) {
      break
    }
    tiles.push(...level)
  }
  return tiles
}

/** Identifies the saved map: the same route over the same area needs nothing new. */
export function areaKey(route: DriverRoute): string {
  const area = routeArea(route)
  return [route.id, ...[area.west, area.south, area.east, area.north].map((value) => value.toFixed(3))].join(':')
}

interface Style {
  sprite?: string
  glyphs?: string
  sources: Record<string, { type: string; url?: string }>
  layers: { layout?: Record<string, unknown> }[]
}

function fontStacks(style: Style): string[] {
  const stacks = new Set<string>()
  for (const layer of style.layers) {
    const font = layer.layout?.['text-font']
    if (Array.isArray(font) && font.every((part) => typeof part === 'string')) {
      stacks.add(font.join(','))
    }
  }
  return [...stacks]
}

async function getJson<T>(cache: Cache, url: string): Promise<T> {
  const response = await fetch(url)
  if (!response.ok) {
    throw new Error(`HTTP ${response.status}`)
  }
  await cache.put(url, response.clone())
  return (await response.json()) as T
}

async function store(cache: Cache, urls: string[]): Promise<number> {
  let saved = 0
  let next = 0
  const worker = async () => {
    while (next < urls.length) {
      const url = urls[next++]
      try {
        const response = await fetch(url)
        if (response.ok) {
          await cache.put(url, response)
          saved++
        }
      } catch {
        // Lost signal halfway: what was saved stays, the next download tries again
      }
    }
  }
  await Promise.all(Array.from({ length: PARALLEL }, worker))
  return saved
}

let saving: Promise<void> | null = null

/**
 * Saves the map of the route's area if it is not saved yet: once per route, again only if stops move it. Runs in
 * the background after the route downloads; without signal or cache support it does nothing.
 */
export function saveRouteMap(route: DriverRoute): Promise<void> {
  saving ??= save(route).finally(() => {
    saving = null
  })
  return saving
}

async function save(route: DriverRoute): Promise<void> {
  if (typeof caches === 'undefined' || !navigator.onLine) {
    return
  }
  const key = areaKey(route)
  if ((await savedMap())?.area === key) {
    return
  }
  // A new route replaces the previous one's map
  await caches.delete(CACHE)
  const cache = await caches.open(CACHE)
  const style = await getJson<Style>(cache, MAP_STYLE)
  const urls: string[] = []
  if (style.sprite) {
    urls.push(...['.json', '.png', '@2x.json', '@2x.png'].map((suffix) => `${style.sprite}${suffix}`))
  }
  if (style.glyphs) {
    for (const stack of fontStacks(style)) {
      for (const range of GLYPH_RANGES) {
        urls.push(style.glyphs.replace('{fontstack}', stack).replace('{range}', range))
      }
    }
  }
  for (const source of Object.values(style.sources)) {
    if (source.type !== 'vector' || !source.url) {
      continue
    }
    const index = await getJson<{ tiles: string[]; maxzoom?: number }>(cache, source.url)
    const template = index.tiles[0]
    const maxZoom = Math.min(MAX_ZOOM, index.maxzoom ?? MAX_ZOOM)
    for (const tile of tilesFor(routeArea(route), MIN_ZOOM, maxZoom)) {
      const [z, x, y] = tile.split('/')
      urls.push(template.replace('{z}', z).replace('{x}', x).replace('{y}', y))
    }
  }
  const files = await store(cache, urls)
  // Only a complete enough save counts; a partial one is tried again on the next download
  if (files >= urls.length * 0.95) {
    await db.meta.put({ key: 'map', area: key, files, at: new Date().toISOString() })
  }
}
