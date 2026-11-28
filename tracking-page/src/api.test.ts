import { describe, expect, it } from 'vitest'
import { pageFromPath } from './api'

const TOKEN = 'abcdefghijklmnopqrstuvwxyz012345'

describe('pageFromPath', () => {
  it('opens a delivery from /s/ and the store page from /t/', () => {
    expect(pageFromPath(`/s/${TOKEN}`)).toEqual({ kind: 'track', link: { token: TOKEN, unsubscribe: false } })
    expect(pageFromPath(`/s/${TOKEN}/baja`)).toEqual({ kind: 'track', link: { token: TOKEN, unsubscribe: true } })
    expect(pageFromPath(`/t/${TOKEN}`)).toEqual({ kind: 'store', token: TOKEN })
    expect(pageFromPath(`/t/${TOKEN}/`)).toEqual({ kind: 'store', token: TOKEN })
  })

  it('finds nothing on other paths or short tokens', () => {
    expect(pageFromPath('/')).toBeNull()
    expect(pageFromPath('/t/short')).toBeNull()
    expect(pageFromPath(`/t/${TOKEN}/baja`)).toBeNull()
  })
})
