import { useQuery } from '@tanstack/react-query'
import { useMemo } from 'react'
import { alerts, dispatch } from '../api/endpoints'
import type { CustomerRequestView, DriverChatInboxItem, IncidentInboxItem } from '../api/types'
import { addDays, isoDateOf, longDate, today } from '../lib/format'
import { CUSTOMER_REQUEST, INCIDENT_KINDS } from '../lib/labels'
import { tr } from '../lib/i18n'

/** The days Messages opens with, and the ones the sidebar counts. */
export const DEFAULT_DAYS = 7
/** The API lists at most this many days at once. */
export const MAX_DAYS = 31

/**
 * One row of the inbox: a conversation with a driver about an incident, a driver's general conversation of a day, or
 * a store's report.
 */
export type InboxItem =
  | { key: string; source: 'driver'; at: string; pending: boolean; thread: IncidentInboxItem }
  | { key: string; source: 'chat'; at: string; pending: boolean; chat: DriverChatInboxItem }
  | { key: string; source: 'store'; at: string; pending: boolean; request: CustomerRequestView }

const PREFIX: Record<InboxItem['source'], string> = { driver: 'chofer', chat: 'chat', store: 'tienda' }

export function keyOf(source: InboxItem['source'], id: string): string {
  return `${PREFIX[source]}-${id}`
}

/** A driver's general conversation is one per day. */
export function chatKey(driverId: string, serviceDate: string): string {
  return keyOf('chat', `${serviceDate}_${driverId}`)
}

/** The last week, today included. */
export function defaultRange(todayDate = today()): { from: string; to: string } {
  return { from: addDays(todayDate, -(DEFAULT_DAYS - 1)), to: todayDate }
}

/** How many days the range covers, both included; 0 when it ends before it starts. */
export function daysIn(from: string, to: string): number {
  const days = Math.round((Date.parse(`${to}T00:00:00Z`) - Date.parse(`${from}T00:00:00Z`)) / 86_400_000) + 1
  return Number.isFinite(days) ? Math.max(0, days) : 0
}

/** Every kind in one list, the most recently moved first. */
export function mergeInbox(
  threads: IncidentInboxItem[],
  requests: CustomerRequestView[],
  chats: DriverChatInboxItem[] = [],
): InboxItem[] {
  const items: InboxItem[] = [
    ...chats.map((chat) => ({
      key: chatKey(chat.driverId, chat.serviceDate),
      source: 'chat' as const,
      at: chat.lastAt,
      pending: chat.pending,
      chat,
    })),
    ...threads.map((thread) => ({
      key: keyOf('driver', thread.incident.id),
      source: 'driver' as const,
      at: thread.lastAt,
      pending: thread.pending,
      thread,
    })),
    ...requests.map((request) => ({
      key: keyOf('store', request.id),
      source: 'store' as const,
      at: request.repliedAt ?? request.createdAt,
      pending: request.pending,
      request,
    })),
  ]
  return items.sort((a, b) => b.at.localeCompare(a.at))
}

/** Who wrote: the chips over the list. */
export type SourceFilter = 'todos' | 'choferes' | 'tiendas'

export function sourceFilterOf(value: string | null): SourceFilter {
  return value === 'choferes' || value === 'tiendas' ? value : 'todos'
}

export function inSource(item: InboxItem, filter: SourceFilter): boolean {
  return filter === 'todos' || (filter === 'tiendas') === (item.source === 'store')
}

/** What a row of the list says: who, about what, and the last thing written. */
export interface ItemSummary {
  /** The driver or the store */
  name: string
  /** The truck, when there is one */
  vehicle: string | null
  /** The incident, the general chat or what the store asked */
  topic: string
  /** The last message; "Tú: " when the office wrote it */
  preview: string
}

export function summarize(item: InboxItem): ItemSummary {
  if (item.source === 'driver') {
    const { thread } = item
    return {
      name: thread.driverName ?? tr('Chofer', 'Driver'),
      vehicle: thread.vehicleName,
      topic: `${INCIDENT_KINDS[thread.incident.kind] ?? thread.incident.kind}${thread.customerName ? ` · ${thread.customerName}` : ''}`,
      preview: thread.lastBody
        ? `${thread.lastAuthor === 'OFFICE' ? tr('Tú: ', 'You: ') : ''}${thread.lastBody}`
        : (thread.incident.description ?? tr('Reportó el incidente sin mensaje', 'Reported the incident without a message')),
    }
  }
  if (item.source === 'chat') {
    const { chat } = item
    return {
      name: chat.driverName,
      vehicle: chat.vehicleName,
      topic: tr('Conversación general', 'General conversation'),
      preview: `${chat.lastAuthor === 'OFFICE' ? tr('Tú: ', 'You: ') : ''}${chat.lastBody}`,
    }
  }
  const { request } = item
  return {
    name: request.customerName ?? tr('Cliente', 'Customer'),
    vehicle: request.vehicleName,
    topic: capitalize(CUSTOMER_REQUEST[request.kind]),
    preview: request.reply ? `${tr('Tú: ', 'You: ')}${request.reply}` : (request.message ?? describeRequest(request)),
  }
}

/** "Dejó indicaciones" from "dejó indicaciones": labels written to follow a name start a line here. */
export function capitalize(text: string): string {
  return text.charAt(0).toUpperCase() + text.slice(1)
}

/** A store's report without words: the day it prefers, when it asked for another. */
export function describeRequest(request: CustomerRequestView): string {
  return request.kind === 'RESCHEDULE' && request.preferredDate
    ? tr(`Prefiere recibir el ${longDate(request.preferredDate)}`, `Prefers delivery on ${longDate(request.preferredDate)}`)
    : tr('Sin mensaje', 'No message')
}

function fold(text: string): string {
  return text.normalize('NFD').replace(/\p{Diacritic}/gu, '').toLowerCase()
}

/** Whether a row mentions every word searched, ignoring case and accents. */
export function matchesSearch(item: InboxItem, query: string): boolean {
  const words = fold(query).split(/\s+/).filter(Boolean)
  if (words.length === 0) {
    return true
  }
  const summary = summarize(item)
  const text = fold([summary.name, summary.vehicle, summary.topic, summary.preview].filter(Boolean).join(' '))
  return words.every((word) => text.includes(word))
}

/** The rows under a heading per day, in the order they came. */
export function groupByDay(items: InboxItem[]): { day: string; items: InboxItem[] }[] {
  const groups: { day: string; items: InboxItem[] }[] = []
  for (const item of items) {
    const day = isoDateOf(new Date(item.at))
    const group = groups.at(-1)
    if (group?.day === day) {
      group.items.push(item)
    } else {
      groups.push({ day, items: [item] })
    }
  }
  return groups
}

/** "JP" for Juan Pérez, "AD" for Abarrotes Don Chuy: what the avatar shows. */
export function initials(name: string): string {
  const words = name.replace(/[^\p{L}\p{N}\s]/gu, ' ').split(/\s+/).filter(Boolean)
  if (words.length === 0) {
    return '?'
  }
  const letters = words.length === 1 ? words[0].slice(0, 2) : `${words[0][0]}${words[1][0]}`
  return letters.toUpperCase()
}

/**
 * The conversations and reports of those days. Messages and the sidebar's counter share the cache entries, so the
 * counter moves as soon as the office answers.
 */
export function useInbox(from: string, to: string, enabled = true) {
  const valid = enabled && daysIn(from, to) >= 1 && daysIn(from, to) <= MAX_DAYS
  const threads = useQuery({
    queryKey: ['incident-threads', from, to],
    queryFn: () => dispatch.incidentThreads(from, to),
    refetchInterval: 60_000,
    enabled: valid,
  })
  const requests = useQuery({
    queryKey: ['customer-requests', from, to],
    queryFn: () => alerts.requests(from, to),
    refetchInterval: 60_000,
    enabled: valid,
  })
  const chats = useQuery({
    queryKey: ['driver-chats', from, to],
    queryFn: () => dispatch.driverChats(from, to),
    refetchInterval: 60_000,
    enabled: valid,
  })
  const items = useMemo(
    () => mergeInbox(threads.data ?? [], requests.data ?? [], chats.data ?? []),
    [threads.data, requests.data, chats.data],
  )
  return {
    items,
    pending: items.filter((item) => item.pending).length,
    isPending: valid && (threads.isPending || requests.isPending || chats.isPending),
    error: threads.error ?? requests.error ?? chats.error,
  }
}
