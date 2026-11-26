import { useMutation } from '@tanstack/react-query'
import { Archive, ArchiveRestore, type LucideIcon } from 'lucide-react'
import { ApiError } from '../api/http'
import { dateTime } from '../lib/format'
import { useToast } from './toast'
import { ButtonSpinner, EmptyState, ErrorMessage, Spinner, messageOf } from './ui'
import { tr } from '../lib/i18n'

/** One archived record, whatever the catalog. */
export interface ArchivedRow {
  key: string
  icon: LucideIcon
  title: string
  detail?: string | null
  archivedAt: string
  /** Why it cannot come back yet; null when it can */
  blocker?: string | null
  restore: () => Promise<void>
}

/**
 * What was archived, the latest first, each with a button that brings it back as it was. Rows that cannot come back
 * yet say why instead.
 */
export function ArchivedList({
  rows,
  loading,
  error,
  canRestore,
  onRestored,
  emptyText,
}: {
  rows: ArchivedRow[] | undefined
  loading: boolean
  error: unknown
  canRestore: boolean
  onRestored: () => void
  emptyText: string
}) {
  if (loading) {
    return <Spinner />
  }
  if (error) {
    return <ErrorMessage error={error} />
  }
  if (!rows || rows.length === 0) {
    return (
      <EmptyState icon={Archive} title={tr('Nada archivado', 'Nothing archived')}>
        {emptyText}
      </EmptyState>
    )
  }
  return (
    <section className="card flush">
      <ul className="list">
        {rows.map((row) => (
          <li key={row.key}>
            <ArchivedItem row={row} canRestore={canRestore} onRestored={onRestored} />
          </li>
        ))}
      </ul>
    </section>
  )
}

function ArchivedItem({ row, canRestore, onRestored }: { row: ArchivedRow; canRestore: boolean; onRestored: () => void }) {
  const toast = useToast()
  const restore = useMutation({
    mutationFn: row.restore,
    onSuccess: () => {
      toast.success(
        tr(`${row.title} restaurado`, `${row.title} restored`),
        tr('Vuelve a aparecer en el catálogo y para planificar.', 'It shows up again in the catalog and for planning.'),
      )
      onRestored()
    },
    onError: (error) =>
      toast.error(tr('No se pudo restaurar', 'Could not restore'), error instanceof ApiError ? messageOf(error) : undefined),
  })
  const Icon = row.icon
  return (
    <div className="list-row">
      <span className="list-icon">
        <Icon />
      </span>
      <span className="grow">
        <strong>
          {row.title}
          {row.detail && <span className="muted"> · {row.detail}</span>}
        </strong>
        <small>
          Archivado el {dateTime(row.archivedAt)}
          {row.blocker && ` · ${row.blocker}`}
        </small>
      </span>
      {canRestore && (
        <button
          type="button"
          className="secondary"
          disabled={Boolean(row.blocker) || restore.isPending}
          onClick={() => restore.mutate()}
        >
          {restore.isPending ? <ButtonSpinner /> : <ArchiveRestore />}
          {tr('Restaurar', 'Restore')}
        </button>
      )}
    </div>
  )
}
