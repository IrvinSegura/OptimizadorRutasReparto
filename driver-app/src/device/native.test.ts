import { describe, expect, it } from 'vitest'
import { activationCode } from '../screens/Access'
import { apiUrl, nativeRequest, responseOf, serverOfLink, travelsNatively } from './native'

describe('the installed app', () => {
  it('calls the API by its full address only when it has one', () => {
    expect(apiUrl('/api/v1/driver/routes/today', 'https://api.example.com')).toBe('https://api.example.com/api/v1/driver/routes/today')
    expect(apiUrl('/api/v1/driver/routes/today', '')).toBe('/api/v1/driver/routes/today')
  })

  it('talks to the server of the pasted link, which must be https', () => {
    expect(serverOfLink(' https://chofer.example.com/?token=abc123 ')).toBe('https://chofer.example.com')
    expect(serverOfLink('https://palabras-al-azar.trycloudflare.com/?token=abc')).toBe('https://palabras-al-azar.trycloudflare.com')
    // Only the code: the server it has, or the build's
    expect(serverOfLink('abc123')).toBeNull()
    expect(() => serverOfLink('http://localhost:5174/?token=abc')).toThrow(/https/)
  })

  it('stays in the browser outside the app', () => {
    expect(travelsNatively({ method: 'POST', body: '{}' })).toBe(false)
  })

  it('hands Android the JSON as an object and the headers as they are', () => {
    const request = nativeRequest(
      'https://api.example.com/api/v1/driver/locations:batch',
      { method: 'POST', headers: { 'Content-Type': 'application/json', Authorization: 'Bearer x' }, body: '{"routeId":"r1","points":[]}' },
      20_000,
    )
    expect(request).toMatchObject({
      method: 'POST',
      data: { routeId: 'r1', points: [] },
      headers: { 'content-type': 'application/json', authorization: 'Bearer x' },
      readTimeout: 20_000,
      responseType: 'text',
    })
    expect(nativeRequest('/x', {}, 1).data).toBeUndefined()
    expect(nativeRequest('/x', {}, 1).method).toBe('GET')
  })

  it('turns Android answers into the responses the app already reads', async () => {
    const ok = responseOf({ status: 200, headers: { 'Content-Type': 'application/json' }, data: '{"accepted":3}', url: '' })
    expect(ok.ok).toBe(true)
    expect(await ok.json()).toEqual({ accepted: 3 })
    // Android may parse it already
    expect(await responseOf({ status: 422, headers: {}, data: { code: 'WEAK_PIN' }, url: '' }).json()).toEqual({ code: 'WEAK_PIN' })
    expect(responseOf({ status: 204, headers: {}, data: '', url: '' }).status).toBe(204)
  })

  it('takes the activation code from the pasted link or alone', () => {
    expect(activationCode(' https://chofer.example.com/?token=abc123 ')).toBe('abc123')
    expect(activationCode('abc123')).toBe('abc123')
    expect(activationCode('https://chofer.example.com/')).toBe('https://chofer.example.com/')
  })
})
