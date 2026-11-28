import { describe, expect, it } from 'vitest'
import { linkFromPath, tokenFromPath, type PublicStopView } from './api'
import { addDays, errorText, failureText, firstOtherDay, isPast, money, phaseOf, quantity, stepIndex, telUrl, time, whatsAppUrl, windows } from './format'

const base: PublicStopView = {
  organizationName: 'Abarrotes',
  customerName: 'Tienda',
  address: null,
  status: 'PENDING',
  routeStatus: 'STARTED',
  serviceDate: '2026-11-11',
  timeZone: 'America/Mexico_City',
  stopsBefore: 2,
  next: false,
  eta: '2026-11-11T17:40:00Z',
  windows: [],
  arrivedAt: null,
  completedAt: null,
  destination: null,
  vehicle: null,
  driverName: null,
  orderRefs: [],
  canRate: false,
  rating: null,
  receipt: null,
  contactPhone: null,
  requests: [],
  canRequest: true,
  canReport: false,
  unsubscribed: false,
  otherVisits: [],
  failureReason: null,
  canReschedule: false,
  brandColor: null,
  logoUrl: null,
}

describe('tracking page formats', () => {
  it('reads the token only from a tracking path', () => {
    expect(tokenFromPath('/s/abcdefghijklmnopqrstuvwxyz012345')).toBe('abcdefghijklmnopqrstuvwxyz012345')
    expect(tokenFromPath('/s/short')).toBeNull()
    expect(tokenFromPath('/other/abcdefghijklmnopqrstuvwxyz')).toBeNull()
  })

  it('tells the unsubscribe link from the tracking one', () => {
    const token = 'abcdefghijklmnopqrstuvwxyz012345'
    expect(linkFromPath(`/s/${token}`)).toEqual({ token, unsubscribe: false })
    expect(linkFromPath(`/s/${token}/baja`)).toEqual({ token, unsubscribe: true })
    expect(linkFromPath(`/s/${token}/otra`)).toBeNull()
  })

  it('dials and writes to the office phone', () => {
    expect(telUrl('+52 (55) 1234-5678')).toBe('tel:+525512345678')
    // A Mexican number without its country code gets 52; one with it keeps it
    expect(whatsAppUrl('55 1234 5678', 'Hola')).toBe('https://wa.me/525512345678?text=Hola')
    expect(whatsAppUrl('+1 415 555 0100', 'Hola mundo')).toBe('https://wa.me/14155550100?text=Hola%20mundo')
  })

  it('counts days across months and explains errors in Spanish', () => {
    expect(addDays('2026-11-30', 1)).toBe('2026-12-01')
    expect(addDays('2026-12-31', 30)).toBe('2027-01-30')
    expect(errorText('TOO_MANY_REQUESTS')).toContain('llama a la oficina')
    expect(errorText('SOMETHING_ELSE')).toContain('No se pudo enviar')
  })

  it('tells the customer where the delivery is', () => {
    expect(phaseOf({ ...base, routeStatus: 'ASSIGNED' })).toBe('preparing')
    expect(phaseOf(base)).toBe('onTheWay')
    expect(phaseOf({ ...base, next: true })).toBe('next')
    expect(phaseOf({ ...base, status: 'ARRIVED' })).toBe('arrived')
    // A cancelled delivery never shows the truck coming, even while its route runs
    expect(phaseOf({ ...base, status: 'CANCELLED' })).toBe('cancelled')
    expect(stepIndex('cancelled')).toBe(3)
    expect(phaseOf({ ...base, status: 'PARTIALLY_DELIVERED' })).toBe('delivered')
    expect(phaseOf({ ...base, status: 'FAILED' })).toBe('failed')
    expect(stepIndex('arrived')).toBe(2)
  })

  it('writes times in the organization zone', () => {
    expect(time('2026-11-11T17:40:00Z', 'America/Mexico_City')).toBe('11:40')
    expect(windows([])).toBe('Todo el día')
    expect(windows([{ opens: '09:00:00', closes: '13:00:00' }])).toBe('09:00 a 13:00')
  })

  it('writes receipt quantities and money as the store reads them', () => {
    expect(quantity('WEIGHT', 150_000)).toBe('150 kg')
    expect(quantity('BOXES', 1)).toBe('1 caja')
    expect(quantity('BOXES', 12)).toBe('12 cajas')
    expect(money(125_000, 'MXN')).toBe('$1,250.00')
  })

  it('explains a failed delivery in the customer words', () => {
    expect(failureText('CUSTOMER_CLOSED')).toBe('el negocio estaba cerrado')
    expect(failureText('SOMETHING_NEW')).toBe('hubo un imprevisto en la ruta')
    expect(failureText(null)).toBeNull()
  })

  it('never offers today or an earlier day for another delivery', () => {
    expect(firstOtherDay('2026-11-11', '2026-11-13')).toBe('2026-11-14')
    expect(firstOtherDay('2026-11-20', '2026-11-13')).toBe('2026-11-21')
  })

  it('knows when an estimate already passed', () => {
    const now = Date.parse("2026-11-11T18:00:00Z")
    expect(isPast('2026-11-11T17:40:00Z', now)).toBe(true)
    expect(isPast('2026-11-11T18:20:00Z', now)).toBe(false)
    expect(isPast(null, now)).toBe(false)
  })
})
