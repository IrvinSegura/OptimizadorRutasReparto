import { describe, expect, it } from 'vitest'
import { tilesFor } from './map-cache'

// Monterrey's center, about 6 km across
const AREA = { west: -100.35, south: 25.65, east: -100.29, north: 25.70 }

describe('tilesFor', () => {
  it('covers the area at every zoom, from the widest down', () => {
    const tiles = tilesFor(AREA, 9, 14, 10_000)
    expect(tiles[0].startsWith('9/')).toBe(true)
    expect(tiles.at(-1)!.startsWith('14/')).toBe(true)
    // Zoom 9 is one tile for the whole city; zoom 14 several
    expect(tiles.filter((tile) => tile.startsWith('9/'))).toHaveLength(1)
    expect(tiles.filter((tile) => tile.startsWith('14/')).length).toBeGreaterThan(4)
  })

  it('stops before the zoom that would pass the limit', () => {
    const all = tilesFor(AREA, 9, 14, 10_000)
    const deepest = all.filter((tile) => tile.startsWith('14/')).length
    const limited = tilesFor(AREA, 9, 14, all.length - deepest)
    expect(limited.some((tile) => tile.startsWith('14/'))).toBe(false)
    expect(limited.some((tile) => tile.startsWith('13/'))).toBe(true)
  })

  it('names the tile Monterrey falls in at zoom 10', () => {
    expect(tilesFor({ west: -100.31, south: 25.68, east: -100.31, north: 25.68 }, 10, 10)).toEqual(['10/226/436'])
  })
})
