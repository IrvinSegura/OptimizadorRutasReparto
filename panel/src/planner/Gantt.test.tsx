import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeAll, beforeEach, describe, expect, it, vi } from 'vitest'
import { Gantt, type GanttDrag } from './Gantt'
import type { RouteView } from './plan'

// jsdom draws nothing: screen and schedule coordinates are taken as the same, so a pointer at x is x on the schedule
beforeAll(() => {
  ;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true
  class Point {
    constructor(
      public x = 0,
      public y = 0,
    ) {}
    matrixTransform() {
      return { x: this.x, y: this.y }
    }
  }
  vi.stubGlobal('DOMPoint', Point)
  const svg = SVGElement.prototype as unknown as Record<string, unknown>
  svg.getScreenCTM = () => ({ inverse: () => ({}) })
  svg.setPointerCapture = () => {}
  svg.releasePointerCapture = () => {}
})

const HOUR = 3_600

function route(vehicleId: string, color: string, stops: [string, number][]): RouteView {
  return {
    route: { vehicleId, leavesAt: 8 * HOUR, returnsAt: 12 * HOUR } as RouteView['route'],
    shift: undefined,
    color,
    stops: stops.map(([id, starts], index) => ({
      stop: {
        visitId: id,
        arrivesAt: starts,
        serviceStartsAt: starts,
        departsAt: starts + 15 * 60,
        waitSeconds: 0,
        lateSeconds: 0,
      } as RouteView['stops'][number]['stop'],
      visit: { id, customerName: `Cliente ${id}` } as RouteView['stops'][number]['visit'],
      sequence: index + 1,
    })),
  }
}

// The schedule runs 8:00–12:00 over 912 units after a 180-unit label column; rows are 34 high under a 24-unit axis
const xAt = (seconds: number) => 180 + ((seconds - 8 * HOUR) / (4 * HOUR)) * 912
const rowY = (row: number) => 24 + row * 34 + 17

const north = route('N', '#111111', [
  ['n1', 9 * HOUR],
  ['n2', 10 * HOUR],
])
const south = route('S', '#222222', [
  ['s1', 9 * HOUR],
  ['s2', 11 * HOUR],
])

let container: HTMLDivElement
let root: Root

beforeEach(() => {
  container = document.createElement('div')
  document.body.append(container)
  root = createRoot(container)
})

afterEach(() => {
  act(() => root.unmount())
  container.remove()
})

function pointer(target: Element, type: string, x: number, y: number) {
  act(() => {
    target.dispatchEvent(new MouseEvent(type, { bubbles: true, clientX: x, clientY: y, button: 0 }))
  })
}

describe('Gantt drag', () => {
  it('labels where the stop would go while dragging and hands the row and time over on release', () => {
    const drag: GanttDrag = {
      onStart: vi.fn(),
      onEnd: vi.fn(),
      hint: vi.fn((_visitId, drop) =>
        drop
          ? { title: `Camión ${drop.view.route.vehicleId}`, detail: '+$12.00 · +1.2 km', tone: 'worse' as const }
          : { title: 'Suelta sobre una ruta', detail: null, tone: 'neutral' as const },
      ),
    }
    act(() => root.render(<Gantt routes={[north, south]} selected={null} onSelect={() => {}} drag={drag} />))
    const svg = container.querySelector('svg')!
    const n1 = container.querySelectorAll('.gantt-stop')[0]

    pointer(n1, 'pointerdown', xAt(9 * HOUR + 300), rowY(0))
    // A press alone is not a drag yet: no label
    expect(container.querySelector('.drag-hint')).toBeNull()

    pointer(svg, 'pointermove', xAt(10.5 * HOUR), rowY(1))
    expect(drag.onStart).toHaveBeenCalledWith('n1')
    const hint = container.querySelector('.drag-hint') as HTMLElement
    expect(hint.textContent).toBe('Camión S+$12.00 · +1.2 km')
    expect(hint.dataset.tone).toBe('worse')
    const [visitId, drop] = vi.mocked(drag.hint!).mock.lastCall!
    expect(visitId).toBe('n1')
    expect(drop?.view).toBe(south)
    expect(drop!.seconds).toBeCloseTo(10.5 * HOUR, -1)
    // The label replaces the schedule's own "n.ª parada" text
    expect(container.querySelector('.gantt-drop-label')).toBeNull()

    // Off the rows it says where to let go
    pointer(svg, 'pointermove', xAt(10.5 * HOUR), rowY(3))
    expect(container.querySelector('.drag-hint')?.textContent).toBe('Suelta sobre una ruta')

    pointer(svg, 'pointermove', xAt(10.5 * HOUR), rowY(1))
    pointer(svg, 'pointerup', xAt(10.5 * HOUR), rowY(1))
    expect(drag.onEnd).toHaveBeenCalledWith('n1', { view: south, seconds: expect.closeTo(10.5 * HOUR, -1) })
    expect(container.querySelector('.drag-hint')).toBeNull()
  })

  it('shows the place number on the schedule when the page gives no label', () => {
    const drag: GanttDrag = { onStart: vi.fn(), onEnd: vi.fn() }
    act(() => root.render(<Gantt routes={[north, south]} selected={null} onSelect={() => {}} drag={drag} />))
    const svg = container.querySelector('svg')!
    pointer(container.querySelectorAll('.gantt-stop')[0], 'pointerdown', xAt(9 * HOUR + 300), rowY(0))
    pointer(svg, 'pointermove', xAt(10.5 * HOUR), rowY(1))
    expect(container.querySelector('.drag-hint')).toBeNull()
    // Between s1 (9:00) and s2 (11:00): second place
    expect(container.querySelector('.gantt-drop-label')?.textContent).toBe('2.ª parada')
  })
})
