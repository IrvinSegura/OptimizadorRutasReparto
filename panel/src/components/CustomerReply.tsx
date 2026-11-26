import { useMutation, useQueryClient } from '@tanstack/react-query'
import { Reply, Send } from 'lucide-react'
import { useState } from 'react'
import { alerts } from '../api/endpoints'
import { useToast } from './toast'
import { ButtonSpinner, ErrorMessage, Field } from './ui'
import { tr } from '../lib/i18n'

export const MAX_REPLY = 500

/**
 * Sends the office's one answer to a store and says by which channels it left. Shared by the reply form below and the
 * chat box in Messages.
 */
export function useCustomerReply(requestId: string) {
  const queryClient = useQueryClient()
  const toast = useToast()
  return useMutation({
    mutationFn: (text: string) => alerts.reply(requestId, text.trim()),
    onSuccess: (sent) => {
      if (sent.channels.length === 0) {
        toast.info(
          tr('Respuesta guardada', 'Reply saved'),
          tr(
            'El cliente no tiene WhatsApp ni correo: la verá en su página de seguimiento. Si urge, llámalo.',
            'The customer has no WhatsApp or email: they will see it on their tracking page. If it is urgent, call them.',
          ),
        )
      } else {
        toast.success(
          tr('Respuesta enviada', 'Reply sent'),
          tr(
            `Por ${sent.channels.map((channel) => (channel === 'WHATSAPP' ? 'WhatsApp' : 'correo')).join(' y ')}`,
            `By ${sent.channels.map((channel) => (channel === 'WHATSAPP' ? 'WhatsApp' : 'email')).join(' and ')}`,
          ),
        )
      }
      void queryClient.invalidateQueries({ queryKey: ['alerts'] })
      void queryClient.invalidateQueries({ queryKey: ['customer-requests'] })
    },
  })
}

/**
 * The office answers what a store asked or reported, once: the answer reaches it by WhatsApp or email and shows on its
 * tracking page. Monitoring and Messages both show it.
 */
export function CustomerReply({
  requestId,
  reply,
  canWrite,
  startOpen = false,
}: {
  requestId: string
  /** What the office already answered, if it did */
  reply: string | null
  canWrite: boolean
  startOpen?: boolean
}) {
  const [open, setOpen] = useState(startOpen)
  const [text, setText] = useState('')
  const send = useCustomerReply(requestId)
  if (reply) {
    return (
      <p className="customer-reply">
        <Reply />
        <span>
          <strong>{tr('Respondiste:', 'You replied:')}</strong> {reply}
        </span>
      </p>
    )
  }
  if (!canWrite) {
    return null
  }
  if (!open) {
    return (
      <button type="button" className="secondary sm" style={{ alignSelf: 'flex-start' }} onClick={() => setOpen(true)}>
        <Reply />
        {tr('Responder al cliente', 'Reply to the customer')}
      </button>
    )
  }
  return (
    <form
      className="stack-tight"
      onSubmit={(event) => {
        event.preventDefault()
        if (text.trim()) {
          send.mutate(text, {
            onSuccess: () => {
              setOpen(false)
              setText('')
            },
          })
        }
      }}
    >
      <Field
        label={tr('Respuesta', 'Reply')}
        hint={tr(
          'Le llega por WhatsApp o correo y la ve en su página. Solo se responde una vez.',
          'It reaches them by WhatsApp or email and they see it on their page. You can reply only once.',
        )}
      >
        <textarea rows={3} maxLength={MAX_REPLY} value={text} autoFocus onChange={(event) => setText(event.target.value)} />
      </Field>
      <ErrorMessage error={send.error} />
      <div className="actions">
        <button type="button" className="secondary sm" onClick={() => setOpen(false)}>
          {tr('Cancelar', 'Cancel')}
        </button>
        <button type="submit" className="sm" disabled={!text.trim() || send.isPending}>
          {send.isPending ? <ButtonSpinner /> : <Send />}
          {tr('Enviar', 'Send')}
        </button>
      </div>
    </form>
  )
}
