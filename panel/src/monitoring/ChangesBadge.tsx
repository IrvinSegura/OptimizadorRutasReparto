import { BellDot, CheckCheck } from 'lucide-react'
import type { RouteSummary } from '../api/types'
import { Badge } from '../components/ui'
import { changesNotice } from '../lib/format'

/**
 * Whether the driver confirmed the office's last change to the route. Lists pass {@code onlyUnseen}: a read change is
 * no longer news there, only on the route itself.
 */
export function ChangesBadge({ route, onlyUnseen = false }: { route: RouteSummary; onlyUnseen?: boolean }) {
  const notice = changesNotice(route)
  if (!notice || (onlyUnseen && notice.seen)) return null
  const Icon = notice.seen ? CheckCheck : BellDot
  return (
    <Badge tone={notice.seen ? 'success' : 'warning'} title={notice.hint}>
      <Icon size={12} aria-hidden /> {notice.text}
    </Badge>
  )
}
