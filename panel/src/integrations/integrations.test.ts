import { describe, expect, it } from 'vitest'
import type { DeliveryView } from '../api/types'
import { deliveryState, errorLabel, prettyPayload, urlProblem } from './integrations'

function delivery(overrides: Partial<DeliveryView>): DeliveryView {
  return {
    id: 'd1',
    eventId: 'e1',
    eventType: 'order.delivered',
    status: 'PENDING',
    attempts: 0,
    nextAttemptAt: '2026-11-13T18:00:00Z',
    responseStatus: null,
    lastError: null,
    createdAt: '2026-11-13T18:00:00Z',
    deliveredAt: null,
    payload: '{}',
    ...overrides,
  }
}

describe('integrations', () => {
  it('reads the sender reasons in Spanish', () => {
    expect(errorLabel('Answered 500')).toBe('Respondió 500')
    expect(errorLabel('No answer in 10 s')).toBe('No respondió en 10 s')
    expect(errorLabel('Could not connect: ConnectException')).toBe('No se pudo conectar')
    expect(errorLabel('Unknown host pos.example')).toBe('El dominio no existe')
    expect(errorLabel('El webhook se desactivó antes de enviarlo')).toBe('El webhook se desactivó antes de enviarlo')
    expect(errorLabel(null)).toBeNull()
  })

  it('tells a queued delivery from one that is being retried', () => {
    expect(deliveryState(delivery({})).label).toBe('En cola')
    const retrying = deliveryState(delivery({ attempts: 2, lastError: 'Answered 503', responseStatus: 503 }))
    expect(retrying.tone).toBe('warning')
    expect(retrying.detail).toMatch(/^Respondió 503 · intento 3 a las /)
  })

  it('says how a finished delivery went', () => {
    const ok = deliveryState(
      delivery({
        status: 'SUCCEEDED',
        attempts: 2,
        responseStatus: 204,
        nextAttemptAt: null,
        deliveredAt: '2026-11-13T18:01:00Z',
      }),
    )
    expect(ok.tone).toBe('success')
    expect(ok.detail).toMatch(/^Respondió 204 · .* · al intento 2$/)
    const failed = deliveryState(
      delivery({
        status: 'FAILED',
        attempts: 7,
        lastError: 'Answered 404',
        nextAttemptAt: null,
      }),
    )
    expect(failed).toMatchObject({
      tone: 'danger',
      label: 'Falló',
      detail: 'Respondió 404 · 7 intento(s)',
    })
  })

  it('indents JSON and leaves anything else as it came', () => {
    expect(prettyPayload('{"a":1}')).toBe('{\n  "a": 1\n}')
    expect(prettyPayload('no json')).toBe('no json')
  })

  it('accepts the URLs the API accepts', () => {
    expect(urlProblem('https://pos.example.com/hooks?x=1', false)).toBeNull()
    expect(urlProblem('http://pos.example.com/hook', false)).toBe('Debe empezar con https://')
    expect(urlProblem('http://localhost:9000/hook', true)).toBeNull()
    expect(urlProblem('https://user:pass@pos.example.com', false)).toMatch(/usuario/)
    expect(urlProblem('https://pos.example.com/#x', false)).toMatch(/#/)
    expect(urlProblem('pos.example.com', false)).toMatch(/https/)
    expect(urlProblem('  ', false)).toMatch(/Escribe/)
  })
})
