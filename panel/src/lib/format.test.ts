import { describe, expect, it } from 'vitest'
import { fileNameOf } from '../api/http'
import {
  addDays,
  addMonths,
  changesNotice,
  clock,
  duration,
  monthGrid,
  parseTime,
  quantity,
  receivingHours,
  relativeDay,
  secondsOf,
  shortDate,
  shortTime,
  timeLabel,
  toBaseUnits,
} from './format'

describe('format', () => {
  it('shows seconds since midnight as a clock, marking the next day', () => {
    expect(clock(7 * 3_600 + 5 * 60 + 59)).toBe('07:05')
    expect(clock(86_400 + 3_600)).toBe('01:00 (+1)')
  })

  it('reads API times with or without seconds', () => {
    expect(secondsOf('07:30')).toBe(27_000)
    expect(secondsOf('07:30:15')).toBe(27_015)
    expect(shortTime('16:00:00')).toBe('16:00')
  })

  it('rounds durations to minutes', () => {
    expect(duration(59 * 60)).toBe('59 min')
    expect(duration(2 * 3_600)).toBe('2 h')
    expect(duration(2 * 3_600 + 15 * 60)).toBe('2 h 15 min')
  })

  it('converts between the units people use and base units', () => {
    expect(toBaseUnits(3.5, 'WEIGHT')).toBe(3_500)
    expect(toBaseUnits(12, 'BOXES')).toBe(12)
    expect(quantity(3_500_000, 'WEIGHT')).toBe('3,500 kg')
  })

  it('moves dates by whole days across months', () => {
    expect(addDays('2026-11-30', 1)).toBe('2026-12-01')
    expect(addDays('2026-03-01', -1)).toBe('2026-02-28')
  })

  it('takes the UTF-8 file name of a download when there is one', () => {
    expect(fileNameOf(`attachment; filename="hoja.pdf"; filename*=UTF-8''hoja-de-ruta-cami%C3%B3n.pdf`)).toBe(
      'hoja-de-ruta-camión.pdf',
    )
    expect(fileNameOf('attachment; filename="rutas.pdf"')).toBe('rutas.pdf')
    expect(fileNameOf(null)).toBeNull()
  })

  it('sums up when a store receives', () => {
    const morning = [{ opens: '08:00:00', closes: '12:00:00' }]
    expect(receivingHours({})).toEqual(['A cualquier hora'])
    const everyDay = Object.fromEntries(
      ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'].map((day) => [day, morning]),
    )
    expect(receivingHours(everyDay)).toEqual(['Todos los días · 08:00–12:00'])
    expect(
      receivingHours({ MONDAY: morning, TUESDAY: morning, SATURDAY: [{ opens: '09:00', closes: '13:00' }] }),
    ).toEqual(['Lu Ma · 08:00–12:00', 'Sá · 09:00–13:00'])
  })
})

describe('times and calendars', () => {
  it('reads times the way people type them', () => {
    expect(parseTime('8')).toBe('08:00')
    expect(parseTime('830')).toBe('08:30')
    expect(parseTime('0830')).toBe('08:30')
    expect(parseTime('20:30')).toBe('20:30')
    expect(parseTime('8:30 p. m.')).toBe('20:30')
    expect(parseTime('12 am')).toBe('00:00')
    expect(parseTime('12pm')).toBe('12:00')
    expect(parseTime('25:00')).toBeNull()
    expect(parseTime('13 pm')).toBeNull()
    expect(parseTime('mañana')).toBeNull()
  })

  it('says times in twelve hours', () => {
    expect(timeLabel('00:15')).toBe('12:15 a. m.')
    expect(timeLabel('08:30')).toBe('8:30 a. m.')
    expect(timeLabel('20:05')).toBe('8:05 p. m.')
  })

  it('lays a month out in six weeks starting on Monday', () => {
    const days = monthGrid('2026-11')
    expect(days).toHaveLength(42)
    // November 1st, 2026 is a Sunday: the grid opens on Monday, October 26th
    expect(days[0]).toBe('2026-10-26')
    expect(days[6]).toBe('2026-11-01')
    expect(addMonths('2026-12', 1)).toBe('2027-01')
    expect(addMonths('2026-01', -1)).toBe('2025-12')
  })

  it('writes a day short', () => {
    expect(shortDate('2026-11-13')).toBe('Vie 13 nov 2026')
  })

  it('names the days next to today', () => {
    expect(relativeDay('2026-11-13', '2026-11-12')).toBe('Mañana')
    expect(relativeDay('2026-11-11', '2026-11-12')).toBe('Ayer')
    expect(relativeDay('2026-11-20', '2026-11-12')).toBeNull()
  })
})

describe('changesNotice', () => {
  const changedAt = '2026-11-13T18:00:00Z'

  it('says nothing about a route the office never changed, or a finished one', () => {
    expect(changesNotice({ status: 'STARTED', changedAt: null, changesSeenAt: null })).toBeNull()
    expect(changesNotice({ status: 'COMPLETED', changedAt, changesSeenAt: null })).toBeNull()
  })

  it('tells a change the driver has not confirmed from one they read', () => {
    expect(changesNotice({ status: 'STARTED', changedAt, changesSeenAt: null })?.seen).toBe(false)
    // Read an earlier change, not this one
    expect(changesNotice({ status: 'STARTED', changedAt, changesSeenAt: '2026-11-13T17:00:00Z' })?.seen).toBe(false)
    const seen = changesNotice({ status: 'ASSIGNED', changedAt, changesSeenAt: '2026-11-13T18:02:00Z' })
    expect(seen?.seen).toBe(true)
    expect(seen?.text).toMatch(/^Vio los cambios /)
  })
})
