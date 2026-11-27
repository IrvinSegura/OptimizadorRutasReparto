import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { dispatch } from '../api/endpoints'
import type { IncidentThread as Thread } from '../api/types'
import { ChatClosed, ChatComposer, ChatView } from '../messages/ChatView'
import { tr } from '../lib/i18n'

const MAX_MESSAGE = 1000

/**
 * The conversation with the driver about one incident. The driver's phone is notified of each answer; the panel
 * looks for new messages every few seconds while the thread is open.
 */
export function IncidentThread({
  incidentId,
  canWrite,
  driverName,
  readOnlyNote,
  fill = false,
}: {
  incidentId: string
  canWrite: boolean
  driverName?: string | null
  /** Shown instead of the box when the office cannot write */
  readOnlyNote?: string
  fill?: boolean
}) {
  const queryClient = useQueryClient()
  const thread = useQuery({
    queryKey: ['incident-thread', incidentId],
    queryFn: () => dispatch.incidentThread(incidentId),
    refetchInterval: 15_000,
  })
  const send = useMutation({
    // The id goes with the message, so a retry after a lost answer does not repeat it
    mutationFn: (body: string) => dispatch.postIncidentMessage(incidentId, crypto.randomUUID(), body),
    onSuccess: (updated: Thread) => {
      queryClient.setQueryData(['incident-thread', incidentId], updated)
      void queryClient.invalidateQueries({ queryKey: ['incidents'] })
      void queryClient.invalidateQueries({ queryKey: ['incident-threads'] })
    },
  })
  const driver = driverName ?? tr('Chofer', 'Driver')
  return (
    <ChatView
      fill={fill}
      loading={thread.isPending}
      error={thread.error}
      messages={(thread.data?.messages ?? []).map((message) => ({
        id: message.id,
        mine: message.author === 'OFFICE',
        author: message.author === 'OFFICE' ? tr('Oficina', 'Office') : driver,
        body: message.body,
        at: message.createdAt,
      }))}
      empty={
        canWrite
          ? tr(
              'Aún no hay mensajes. Escribe al chofer para saber más o decirle qué hacer.',
              'No messages yet. Write to the driver to learn more or tell them what to do.',
            )
          : tr('Aún no hay mensajes sobre este incidente.', 'No messages about this incident yet.')
      }
      composer={
        canWrite ? (
          <ChatComposer
            placeholder={tr('Escribe al chofer…', 'Write to the driver…')}
            maxLength={MAX_MESSAGE}
            hint={tr('Le llega como aviso en su teléfono · Enter envía', 'It reaches their phone as a notification · Enter sends')}
            sending={send.isPending}
            error={send.error}
            onSend={(body) => send.mutateAsync(body)}
          />
        ) : readOnlyNote ? (
          <ChatClosed>{readOnlyNote}</ChatClosed>
        ) : null
      }
    />
  )
}
