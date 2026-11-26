import { useMutation } from '@tanstack/react-query'
import { FileDown } from 'lucide-react'
import { download } from '../api/http'
import { ButtonSpinner } from './ui'
import { tr } from '../lib/i18n'

/** Downloads a file the API generates (a PDF unless `accept` says otherwise) with the session's credentials. */
export function DownloadButton({
  path,
  name,
  label,
  link = false,
  accept,
}: {
  path: string
  name: string
  label: string
  link?: boolean
  accept?: string
}) {
  const fetchFile = useMutation({ mutationFn: () => download(path, name, accept) })
  return (
    <>
      <button
        type="button"
        className={link ? 'link' : 'secondary'}
        disabled={fetchFile.isPending}
        onClick={() => fetchFile.mutate()}
      >
        {fetchFile.isPending ? <ButtonSpinner /> : <FileDown />}
        {fetchFile.isPending ? tr('Descargando…', 'Downloading…') : label}
      </button>
      {fetchFile.error && <span className="field-error">{tr('No se pudo descargar.', 'Could not download.')}</span>}
    </>
  )
}
