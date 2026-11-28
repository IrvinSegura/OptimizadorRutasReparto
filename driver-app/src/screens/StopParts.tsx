import { Ban, Check, X } from 'lucide-react'
import type { Stop, StopStatus } from '../api/types'

export function SequenceMark({ status, sequence }: { status: StopStatus; sequence: number }) {
  return (
    <span className="sequence" aria-hidden>
      {status === 'DELIVERED' || status === 'PARTIALLY_DELIVERED' ? (
        <Check />
      ) : status === 'FAILED' ? (
        <X />
      ) : status === 'CANCELLED' ? (
        <Ban />
      ) : (
        sequence
      )}
    </span>
  )
}

export function mapsLink(stop: Stop): string {
  return `https://www.google.com/maps/dir/?api=1&destination=${stop.point.latitude},${stop.point.longitude}`
}
