import { useMutation } from '@tanstack/react-query'
import { FileSpreadsheet, FileUp, ScanSearch, Upload } from 'lucide-react'
import { useRef, useState, type DragEvent, type ReactNode } from 'react'
import type { ImportReport } from '../api/types'
import { useToast } from './toast'
import { ButtonSpinner, ErrorMessage, Modal } from './ui'
import { tr } from '../lib/i18n'

const ACCEPT = '.csv,.xlsx,text/csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'

function sizeOf(bytes: number): string {
  return bytes < 1024 * 1024 ? `${Math.max(1, Math.round(bytes / 1024))} KB` : `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

/**
 * Imports a CSV or Excel file in two steps: a dry run that lists every problem without saving, then the real import.
 * With a clean file everything is imported; when only some rows have problems, the person decides whether to fix the
 * file or import just the good rows.
 */
export function ImportDialog({
  title,
  help,
  extra,
  run,
  onClose,
  onApplied,
}: {
  title: string
  help: ReactNode
  extra?: ReactNode
  run: (file: File, dryRun: boolean, skipInvalid: boolean) => Promise<ImportReport>
  onClose: () => void
  onApplied: (report: ImportReport) => void
}) {
  const toast = useToast()
  const input = useRef<HTMLInputElement>(null)
  const [file, setFile] = useState<File | null>(null)
  const [dragging, setDragging] = useState(false)
  const check = useMutation({ mutationFn: (selected: File) => run(selected, true, false) })
  const apply = useMutation({
    mutationFn: ({ selected, skipInvalid }: { selected: File; skipInvalid: boolean }) =>
      run(selected, false, skipInvalid),
    onSuccess: (report) => {
      if (report.applied) {
        toast.success(
          tr('Importación terminada', 'Import finished'),
          tr(
            `${report.created} nuevos y ${report.updated} actualizados${report.skipped > 0 ? `; ${report.skipped} filas con errores no se importaron` : ''}.`,
            `${report.created} new and ${report.updated} updated${report.skipped > 0 ? `; ${report.skipped} rows with errors were not imported` : ''}.`,
          ),
        )
        onApplied(report)
      }
    },
  })
  const report = apply.data ?? check.data
  const good = check.data ? check.data.created + check.data.updated : 0
  const partial = !!check.data && check.data.errors.length > 0 && good > 0

  const choose = (selected: File | null) => {
    setFile(selected)
    check.reset()
    apply.reset()
    // Checking right away saves a click: the import button stays locked until the check passes anyway
    if (selected) {
      check.mutate(selected)
    }
  }

  const onDrop = (event: DragEvent) => {
    event.preventDefault()
    setDragging(false)
    choose(event.dataTransfer.files?.[0] ?? null)
  }

  return (
    <Modal
      title={title}
      description={tr(
        'Primero se revisa sin guardar; si algunas filas tienen errores, decides si corregirlas o importar solo las correctas.',
        'It is checked first without saving; if some rows have errors, you decide whether to fix them or import only the correct ones.',
      )}
      icon={FileUp}
      onClose={onClose}
      wide
    >
      <div className="stack">
        <div className="help">{help}</div>
        {extra}
        <div
          className={`dropzone${dragging ? ' dragging' : ''}${file ? ' has-file' : ''}`}
          onDragOver={(event) => {
            event.preventDefault()
            setDragging(true)
          }}
          onDragLeave={() => setDragging(false)}
          onDrop={onDrop}
          onClick={() => input.current?.click()}
          role="button"
          tabIndex={0}
          onKeyDown={(event) => (event.key === 'Enter' || event.key === ' ') && input.current?.click()}
        >
          <input
            ref={input}
            type="file"
            accept={ACCEPT}
            hidden
            onChange={(event) => {
              choose(event.target.files?.[0] ?? null)
              event.target.value = ''
            }}
          />
          {file ? (
            <>
              <span className="stat-icon success">
                <FileSpreadsheet />
              </span>
              <span className="grow">
                <strong>{file.name}</strong>
                <small>{sizeOf(file.size)} · {tr('haz clic para elegir otro', 'click to choose another')}</small>
              </span>
            </>
          ) : (
            <>
              <span className="stat-icon">
                <Upload />
              </span>
              <span className="grow">
                <strong>{tr('Arrastra el archivo aquí o haz clic para elegirlo', 'Drag the file here or click to choose it')}</strong>
                <small>{tr('CSV o Excel (.xlsx)', 'CSV or Excel (.xlsx)')}</small>
              </span>
            </>
          )}
        </div>
        <ErrorMessage error={check.error ?? apply.error} />
        {check.isPending && (
          <p className="muted row">
            <ButtonSpinner /> {tr('Revisando el archivo…', 'Checking the file…')}
          </p>
        )}
        {report && <ReportView report={report} />}
        {partial && !apply.data?.applied && (
          <p className="help">
            {tr(
              `Puedes corregir el archivo y revisarlo de nuevo, o importar ahora solo las ${good} filas correctas; las ${check.data?.skipped} filas con errores no se guardarán.`,
              `You can fix the file and check it again, or import only the ${good} correct rows now; the ${check.data?.skipped} rows with errors will not be saved.`,
            )}
          </p>
        )}
        <div className="actions">
          <button type="button" className="secondary" onClick={onClose}>
            {apply.data?.applied ? tr('Listo', 'Done') : tr('Cerrar', 'Close')}
          </button>
          <button
            type="button"
            className="secondary"
            disabled={!file || check.isPending}
            onClick={() => file && check.mutate(file)}
          >
            <ScanSearch />
            {tr('Revisar de nuevo', 'Check again')}
          </button>
          {partial ? (
            <button
              type="button"
              disabled={!file || check.isPending || apply.isPending || apply.data?.applied}
              onClick={() => file && apply.mutate({ selected: file, skipInvalid: true })}
            >
              {apply.isPending ? <ButtonSpinner /> : <FileUp />}
              {tr(`Importar solo las ${good} correctas`, `Import only the ${good} correct ones`)}
            </button>
          ) : (
            <button
              type="button"
              disabled={!file || !check.data || check.data.errors.length > 0 || apply.isPending || apply.data?.applied}
              onClick={() => file && apply.mutate({ selected: file, skipInvalid: false })}
            >
              {apply.isPending ? <ButtonSpinner /> : <FileUp />}
              {tr('Importar', 'Import')}
            </button>
          )}
        </div>
      </div>
    </Modal>
  )
}

function ReportView({ report }: { report: ImportReport }) {
  return (
    <div className={report.errors.length > 0 ? 'alert alert-warning' : 'alert alert-success'}>
      <strong>
        {report.applied
          ? tr(
              `Importado: ${report.created} nuevos y ${report.updated} actualizados de ${report.totalRows} filas${report.skipped > 0 ? `; ${report.skipped} con errores quedaron fuera` : ''}.`,
              `Imported: ${report.created} new and ${report.updated} updated of ${report.totalRows} rows${report.skipped > 0 ? `; ${report.skipped} with errors were left out` : ''}.`,
            )
          : report.errors.length > 0
            ? report.created + report.updated > 0
              ? tr(
                  `${report.skipped} de ${report.totalRows} filas tienen problemas; ${report.created + report.updated} están correctas.`,
                  `${report.skipped} of ${report.totalRows} rows have problems; ${report.created + report.updated} are correct.`,
                )
              : tr(
                  `${report.errors.length} problemas en ${report.totalRows} filas; corrige el archivo y vuelve a revisarlo.`,
                  `${report.errors.length} problems in ${report.totalRows} rows; fix the file and check it again.`,
                )
            : tr(
                `Listo para importar: ${report.created} nuevos y ${report.updated} actualizados de ${report.totalRows} filas.`,
                `Ready to import: ${report.created} new and ${report.updated} updated of ${report.totalRows} rows.`,
              )}
      </strong>
      {report.errors.length > 0 && (
        <div className="table-wrap compact">
          <table className="data-table">
            <thead>
              <tr>
                <th scope="col">{tr('Línea', 'Line')}</th>
                <th scope="col">{tr('Columna', 'Column')}</th>
                <th scope="col">{tr('Problema', 'Problem')}</th>
              </tr>
            </thead>
            <tbody>
              {report.errors.slice(0, 200).map((error, index) => (
                <tr key={index}>
                  <td className="num">{error.line}</td>
                  <td>{error.column ? <code>{error.column}</code> : '—'}</td>
                  <td>{error.message}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}
