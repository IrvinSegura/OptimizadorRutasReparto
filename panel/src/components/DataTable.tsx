import { createColumnHelper, tableFeatures, useTable, type ColumnDef, type RowData } from '@tanstack/react-table'
import type { LucideIcon } from 'lucide-react'
import type { ReactNode } from 'react'
import { EmptyState, Skeleton } from './ui'
import { tr } from '../lib/i18n'

// The panel's tables only lay out rows: paging, filters and order come from the API
export const plainFeatures = tableFeatures({})

export type PlainFeatures = typeof plainFeatures

export function columnHelper<Row extends RowData>() {
  return createColumnHelper<PlainFeatures, Row>()
}

/** What a column may say about its cells, in its `meta`: numbers align right, `className` adds to each cell. */
export interface ColumnLook {
  align?: 'end'
  className?: string
}

function cellClass(meta: unknown): string | undefined {
  const look = (meta ?? {}) as ColumnLook
  return [look.align === 'end' ? 'num' : null, look.className].filter(Boolean).join(' ') || undefined
}

// Varied widths so the placeholder reads as text, not as a grid of bars
const SKELETON_WIDTHS = ['72%', '55%', '84%', '40%', '64%', '48%']

/**
 * Renders rows with TanStack Table; keep {@code columns} at module scope or memoized so models stay cached.
 * While {@code loading} it shows placeholder rows; with no rows, an empty state with {@code empty} as its text.
 */
export function DataTable<Row extends RowData>({
  columns,
  data,
  rowKey,
  empty = tr('Sin resultados.', 'No results.'),
  emptyTitle,
  emptyIcon,
  emptyAction,
  loading = false,
  onRowClick,
  footer,
}: {
  // The value type differs per column, so it stays open here
  columns: ColumnDef<PlainFeatures, Row, any>[]
  data: Row[]
  rowKey: (row: Row) => string
  empty?: ReactNode
  emptyTitle?: string
  emptyIcon?: LucideIcon
  emptyAction?: ReactNode
  loading?: boolean
  onRowClick?: (row: Row) => void
  footer?: ReactNode
}) {
  const table = useTable({ features: plainFeatures, columns, data, getRowId: rowKey })
  return (
    <div className="table-card">
      <div className="table-wrap">
        <table className="data-table">
          <thead>
            {table.getHeaderGroups().map((group) => (
              <tr key={group.id}>
                {group.headers.map((header) => (
                  <th key={header.id} scope="col" className={cellClass(header.column.columnDef.meta)}>
                    {header.isPlaceholder ? null : <table.FlexRender header={header} />}
                  </th>
                ))}
              </tr>
            ))}
          </thead>
          <tbody>
            {loading
              ? Array.from({ length: 6 }, (_, row) => (
                  <tr key={`skeleton-${row}`} aria-hidden>
                    {columns.map((_, cell) => (
                      <td key={cell}>
                        <Skeleton width={SKELETON_WIDTHS[(row + cell) % SKELETON_WIDTHS.length]} />
                      </td>
                    ))}
                  </tr>
                ))
              : table.getRowModel().rows.map((row) => (
                  <tr
                    key={row.id}
                    className={onRowClick ? 'clickable' : undefined}
                    onClick={onRowClick ? () => onRowClick(row.original) : undefined}
                    // A row that opens with a click also opens from the keyboard: Tab to it, Enter to open
                    tabIndex={onRowClick ? 0 : undefined}
                    onKeyDown={
                      onRowClick
                        ? (event) => {
                            if ((event.key === 'Enter' || event.key === ' ') && event.target === event.currentTarget) {
                              event.preventDefault()
                              onRowClick(row.original)
                            }
                          }
                        : undefined
                    }
                  >
                    {row.getAllCells().map((cell) => (
                      <td key={cell.id} className={cellClass(cell.column.columnDef.meta)}>
                        <table.FlexRender cell={cell} />
                      </td>
                    ))}
                  </tr>
                ))}
            {!loading && data.length === 0 && (
              <tr>
                <td colSpan={columns.length} className="empty-cell">
                  <EmptyState icon={emptyIcon} title={emptyTitle} action={emptyAction}>
                    {empty}
                  </EmptyState>
                </td>
              </tr>
            )}
          </tbody>
        </table>
      </div>
      {footer && <div className="table-footer">{footer}</div>}
    </div>
  )
}
