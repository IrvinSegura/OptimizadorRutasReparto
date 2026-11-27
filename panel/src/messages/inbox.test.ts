import { describe, expect, it } from 'vitest'
import type { CustomerRequestView, DriverChatInboxItem, IncidentInboxItem, IncidentView } from '../api/types'
import { daysIn, defaultRange, groupByDay, initials, inSource, matchesSearch, mergeInbox, summarize } from './inbox'

function thread(id: string, lastAt: string, pending: boolean): IncidentInboxItem {
  const incident = { id, routeId: 'r1', kind: 'TRAFFIC', status: 'OPEN' } as IncidentView
  return {
    incident,
    serviceDate: '2026-11-12',
    vehicleName: 'Camión 1',
    driverName: 'Juan',
    customerName: null,
    lastBody: 'Voy tarde',
    lastAuthor: 'DRIVER',
    lastAt,
    pending,
  }
}

function request(id: string, createdAt: string, repliedAt: string | null): CustomerRequestView {
  return {
    id,
    stopId: 's1',
    routeId: 'r1',
    serviceDate: '2026-11-12',
    customerName: 'Tienda 1',
    vehicleName: 'Camión 1',
    kind: 'INSTRUCTIONS',
    message: 'Por atrás',
    preferredDate: null,
    createdAt,
    reply: repliedAt ? 'Va' : null,
    repliedAt,
    alertId: 'a1',
    seenAt: repliedAt,
    pending: repliedAt === null,
  }
}

describe('inbox', () => {
  it('opens on the last seven days, today included', () => {
    expect(defaultRange('2026-11-12')).toEqual({ from: '2026-11-06', to: '2026-11-12' })
    expect(daysIn('2026-11-06', '2026-11-12')).toBe(7)
  })

  it('counts the days of a range and none when it ends before it starts', () => {
    expect(daysIn('2026-11-12', '2026-11-12')).toBe(1)
    expect(daysIn('2026-10-13', '2026-11-12')).toBe(31)
    expect(daysIn('2026-11-12', '2026-11-11')).toBe(0)
  })

  it('puts drivers and stores in one list, the most recently moved first', () => {
    const items = mergeInbox(
      [thread('i1', '2026-11-12T15:00:00Z', true), thread('i2', '2026-11-10T09:00:00Z', false)],
      [request('q1', '2026-11-11T12:00:00Z', null), request('q2', '2026-11-09T12:00:00Z', '2026-11-12T16:00:00Z')],
    )
    expect(items.map((item) => item.key)).toEqual(['tienda-q2', 'chofer-i1', 'tienda-q1', 'chofer-i2'])
    expect(items.filter((item) => item.pending).map((item) => item.key)).toEqual(['chofer-i1', 'tienda-q1'])
  })

  it('adds each driver general conversation, one per driver and day', () => {
    const chat = (driverId: string, serviceDate: string, lastAt: string, pending: boolean): DriverChatInboxItem => ({
      driverId,
      driverName: 'Juan',
      serviceDate,
      vehicleName: 'Camión 1',
      messages: 2,
      lastBody: '¿Puedo cargar diésel?',
      lastAuthor: pending ? 'DRIVER' : 'OFFICE',
      lastAt,
      pending,
    })
    const items = mergeInbox(
      [thread('i1', '2026-11-12T15:00:00Z', false)],
      [],
      [chat('d1', '2026-11-12', '2026-11-12T16:00:00Z', true), chat('d1', '2026-11-11', '2026-11-11T10:00:00Z', false)],
    )
    expect(items.map((item) => item.key)).toEqual(['chat-2026-11-12_d1', 'chofer-i1', 'chat-2026-11-11_d1'])
    expect(items.filter((item) => item.pending).map((item) => item.key)).toEqual(['chat-2026-11-12_d1'])
  })

  it('finds a row by any word of its name, truck, topic or message, ignoring accents and case', () => {
    const [item] = mergeInbox([], [request('q1', '2026-11-11T12:00:00Z', null)])
    expect(matchesSearch(item, 'tienda')).toBe(true)
    expect(matchesSearch(item, 'CAMION 1')).toBe(true)
    expect(matchesSearch(item, 'atrás tienda')).toBe(true)
    expect(matchesSearch(item, 'atras otra')).toBe(false)
    expect(matchesSearch(item, '  ')).toBe(true)
  })

  it('splits the rows under one heading per day, keeping their order', () => {
    const items = mergeInbox(
      [thread('i1', '2026-11-12T15:00:00Z', true), thread('i2', '2026-11-12T13:00:00Z', false)],
      [request('q1', '2026-11-10T12:00:00Z', null)],
    )
    const groups = groupByDay(items)
    expect(groups.map((group) => group.items.length)).toEqual([2, 1])
    expect(groups[0].items.map((item) => item.key)).toEqual(['chofer-i1', 'chofer-i2'])
  })

  it('says who wrote and marks what the office wrote last', () => {
    const [item] = mergeInbox([], [request('q1', '2026-11-11T12:00:00Z', '2026-11-11T13:00:00Z')])
    expect(summarize(item)).toMatchObject({ name: 'Tienda 1', vehicle: 'Camión 1', preview: 'Tú: Va' })
    expect(inSource(item, 'tiendas')).toBe(true)
    expect(inSource(item, 'choferes')).toBe(false)
  })

  it('draws two initials from a name', () => {
    expect(initials('Abarrotes Don Chuy')).toBe('AD')
    expect(initials('Chofer 3')).toBe('C3')
    expect(initials('Ñandú')).toBe('ÑA')
    expect(initials('  ')).toBe('?')
  })
})
