import { useMutation } from '@tanstack/react-query'
import { Archive } from 'lucide-react'
import { useState } from 'react'
import { ApiError } from '../api/http'
import { useToast } from './toast'
import { ButtonSpinner, messageOf } from './ui'
import { tr } from '../lib/i18n'

/**
 * Archives a record after asking once more on the same button; past plans keep what was archived.
 */
export function ArchiveButton({
  what,
  doneTitle,
  run,
  onDone,
}: {
  what: string
  /** The toast once done; by default "<What> archived" in the panel's language */
  doneTitle?: string
  run: () => Promise<void>
  onDone: () => void
}) {
  const toast = useToast()
  const [confirming, setConfirming] = useState(false)
  const capitalized = `${what[0].toUpperCase()}${what.slice(1)}`
  const archive = useMutation({
    mutationFn: run,
    onSuccess: () => {
      toast.success(
        doneTitle ?? tr(`${capitalized} archivado`, `${capitalized} archived`),
        tr('Ya no aparece para planificar; los planes pasados lo conservan.', 'It no longer shows for planning; past plans keep it.'),
      )
      onDone()
    },
    onError: (error) =>
      toast.error(tr('No se pudo archivar', 'Could not archive'), error instanceof ApiError ? messageOf(error) : undefined),
  })
  return (
    <button
      type="button"
      className="secondary danger"
      style={{ marginRight: 'auto' }}
      disabled={archive.isPending}
      onClick={() => (confirming ? archive.mutate() : setConfirming(true))}
    >
      {archive.isPending ? <ButtonSpinner /> : <Archive />}
      {confirming ? tr(`Sí, archivar ${what}`, `Yes, archive ${what}`) : tr('Archivar', 'Archive')}
    </button>
  )
}
