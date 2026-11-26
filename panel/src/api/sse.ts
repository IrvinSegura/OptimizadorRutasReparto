import { authorizedFetch } from './http'

export interface SseEvent {
  event: string
  data: string
  id: string | null
}

/**
 * An incremental reader of the text/event-stream format: feed it chunks as they arrive and it returns the events
 * that each chunk completes. EventSource cannot send the Bearer token, so the stream is read with fetch.
 */
export function createSseParser(): (chunk: string) => SseEvent[] {
  let buffer = ''
  let event = ''
  let data: string[] = []
  let id: string | null = null

  return (chunk) => {
    buffer += chunk
    const events: SseEvent[] = []
    // A trailing \r may be the first half of a \r\n split across chunks: keep it for the next one
    const carry = buffer.endsWith('\r') ? '\r' : ''
    // A line ends in \n, \r\n or \r; the last piece may be incomplete and waits for the next chunk
    const lines = buffer.slice(0, buffer.length - carry.length).split(/\r\n|\r|\n/)
    buffer = (lines.pop() ?? '') + carry
    for (const line of lines) {
      if (line === '') {
        if (data.length > 0) {
          events.push({ event: event || 'message', data: data.join('\n'), id })
        }
        event = ''
        data = []
        continue
      }
      if (line.startsWith(':')) {
        continue
      }
      const colon = line.indexOf(':')
      const field = colon === -1 ? line : line.slice(0, colon)
      let value = colon === -1 ? '' : line.slice(colon + 1)
      if (value.startsWith(' ')) {
        value = value.slice(1)
      }
      if (field === 'event') {
        event = value
      } else if (field === 'data') {
        data.push(value)
      } else if (field === 'id') {
        id = value
      }
    }
    return events
  }
}

/**
 * Follows an event stream until the signal aborts, reconnecting after a pause when the server closes it.
 */
export async function followEvents(
  path: string,
  onEvent: (event: SseEvent) => void,
  signal: AbortSignal,
  onError?: (error: unknown) => void,
): Promise<void> {
  let pause = 1_000
  while (!signal.aborted) {
    try {
      const response = await authorizedFetch(path, { headers: { Accept: 'text/event-stream' }, signal })
      if (!response.ok || !response.body) {
        throw new Error(`HTTP ${response.status}`)
      }
      pause = 1_000
      const parse = createSseParser()
      const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
      try {
        for (;;) {
          const { value, done } = await reader.read()
          if (done) {
            break
          }
          parse(value).forEach(onEvent)
        }
      } finally {
        // Without this, a handler that throws leaves the old stream open: each retry would hold one more of the
        // browser's few connections to the API until every other request waits
        void reader.cancel().catch(() => undefined)
      }
    } catch (error) {
      if (signal.aborted) {
        return
      }
      onError?.(error)
      pause = Math.min(pause * 2, 30_000)
    }
    await new Promise((resolve) => setTimeout(resolve, pause))
  }
}
