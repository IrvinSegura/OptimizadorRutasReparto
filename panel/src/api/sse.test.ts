import { describe, expect, it } from 'vitest'
import { createSseParser } from './sse'

describe('createSseParser', () => {
  it('reads named events and joins multi-line data', () => {
    const parse = createSseParser()
    expect(parse('event: status\ndata: {"a":1}\n\nevent: progress\ndata: one\ndata: two\n\n')).toEqual([
      { event: 'status', data: '{"a":1}', id: null },
      { event: 'progress', data: 'one\ntwo', id: null },
    ])
  })

  it('waits for the blank line when an event arrives in pieces', () => {
    const parse = createSseParser()
    expect(parse('event: prog')).toEqual([])
    expect(parse('ress\ndata: {"score":')).toEqual([])
    expect(parse('"0hard"}\n')).toEqual([])
    expect(parse('\n')).toEqual([{ event: 'progress', data: '{"score":"0hard"}', id: null }])
  })

  it('handles a CRLF split across chunks without dispatching early', () => {
    const parse = createSseParser()
    expect(parse('data: x\r')).toEqual([])
    expect(parse('\ndata: y\r\n\r\n')).toEqual([{ event: 'message', data: 'x\ny', id: null }])
  })

  it('ignores comments and keeps the last id', () => {
    const parse = createSseParser()
    expect(parse(': keep-alive\n\nid: 7\ndata:no space\n\n')).toEqual([{ event: 'message', data: 'no space', id: '7' }])
  })
})
