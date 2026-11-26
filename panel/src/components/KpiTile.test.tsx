// @vitest-environment jsdom
import { ShieldAlert } from 'lucide-react'
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { KpiTile } from './ui'

let root: Root | null = null
let host: HTMLElement | null = null

function render(element: React.ReactElement): HTMLElement {
  ;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true
  host = document.createElement('dl')
  document.body.append(host)
  root = createRoot(host)
  act(() => root!.render(element))
  return host
}

afterEach(() => {
  act(() => root?.unmount())
  host?.remove()
})

describe('KpiTile', () => {
  it('opens what the figure is about when it leads somewhere', () => {
    const onOpen = vi.fn()
    const tile = render(
      <KpiTile label="Reglas duras" icon={ShieldAlert} value="Se rompen" status="bad" onOpen={onOpen} openLabel="ver las reglas" />,
    )
    const button = tile.querySelector('button')!
    expect(button.getAttribute('aria-label')).toBe('Reglas duras: ver las reglas')
    expect(tile.querySelector('.kpi')!.className).toBe('kpi bad clickable')
    act(() => button.click())
    expect(onOpen).toHaveBeenCalledOnce()
  })

  it('is a plain figure when nothing is wrong', () => {
    const tile = render(<KpiTile label="Reglas duras" icon={ShieldAlert} value="Se cumplen" status="ok" />)
    expect(tile.querySelector('button')).toBeNull()
    expect(tile.querySelector('.kpi')!.className).toBe('kpi ok')
  })
})
