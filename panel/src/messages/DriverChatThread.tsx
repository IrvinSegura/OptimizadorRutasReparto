import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { dispatch } from '../api/endpoints'
import type { DriverChat } from '../api/types'
import { ChatClosed, ChatComposer, ChatView } from './ChatView'
import { tr } from '../lib/i18n'

const MAX_MESSAGE = 1000

/**
 * A driver's general conversation with the office on one day, for what is not about an incident: a question, a
 * delay, a change of plans. Only today's conversation takes new messages; the panel looks for new ones while open.
 */
export function DriverChatThread({
  driverId,
  serviceDate,
  canWrite,
  readOnlyNote,
  fill = false,
}: {
  driverId: string
  serviceDate: string
  canWrite: boolean
  /** Shown instead of the box when the office cannot write */
  readOnlyNote?: string
  fill?: boolean
}) {
  const queryClient = useQueryClient()
  const key = ['driver-chat', driverId, serviceDate]
  const chat = useQuery({
    queryKey: key,
    queryFn: () => dispatch.driverChat(driverId, serviceDate),
    refetchInterval: 15_000,
  })
  const send = useMutation({
    // The id goes with the message, so a retry after a lost answer does not repeat it
    mutationFn: (body: string) => dispatch.postDriverMessage(driverId, crypto.randomUUID(), body),
    onSuccess: (updated: DriverChat) => {
      queryClient.setQueryData(key, updated)
      void queryClient.invalidateQueries({ queryKey: ['driver-chats'] })
    },
  })
  const driver = chat.data?.driverName ?? tr('Chofer', 'Driver')
  return (
    <ChatView
      fill={fill}
      loading={chat.isPending}
      error={chat.error}
      messages={(chat.data?.messages ?? []).map((message) => ({
        id: message.id,
        mine: message.author === 'OFFICE',
        author: message.author === 'OFFICE' ? tr('Oficina', 'Office') : driver,
        body: message.body,
        at: message.createdAt,
      }))}
      empty={tr('Aún no hay mensajes este día.', 'No messages this day yet.')}
      composer={
        canWrite ? (
          <ChatComposer
            placeholder={tr(`Escribe a ${driver}…`, `Write to ${driver}…`)}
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
