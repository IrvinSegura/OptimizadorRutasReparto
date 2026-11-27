import { useRef, useState, type PointerEvent as ReactPointerEvent } from 'react'
import { clock, duration, secondsOf } from '../lib/format'
import { scheduleGap, type DropHint } from './drag-drop'
import { timeScaleOf, type RouteView } from './plan'
import './gantt.css'
import './drag.css'
import { tr } from '../lib/i18n'

const LABEL_WIDTH = 180
const ROW_HEIGHT = 34
const AXIS_HEIGHT = 24
const WIDTH = 1_100
// Pointer travel, in schedule units, before pressing a stop becomes dragging it
const DRAG_THRESHOLD = 4

/**
 * Dragging a stop on the schedule: where it was let go, as a row and a time of day, decided by the page.
 */
export interface GanttDrag {
  onStart: (visitId: string) => void
  /** What the label by the pointer says: where the stop would go and what that does to the plan */
  hint?: (visitId: string, drop: { view: RouteView; seconds: number } | null) => DropHint
  /** The row's route and the second of the day it was let go at; null when let go off the routes */
  onEnd: (visitId: string, drop: { view: RouteView; seconds: number } | null) => void
}

interface Dragging {
  visitId: string
  /** Where it was pressed and where the pointer is, in schedule units */
  startX: number
  startY: number
  x: number
  y: number
  /** The pointer in pixels from the schedule's top left corner, for the label that follows it */
  px: number
  py: number
  moved: boolean
}

/**
 * One row per route: the shift in the background, waiting in a light band, and each stop's service as a block in
 * the route's color; a late stop gets a red outline. With `drag`, a stop can be dragged to another time or another
 * row; the page confirms what that does before anything changes.
 */
export function Gantt({
  routes,
  selected,
  onSelect,
  drag,
}: {
  routes: RouteView[]
  selected: string | null
  onSelect: (vehicleId: string | null) => void
  drag?: GanttDrag
}) {
  const svg = useRef<SVGSVGElement>(null)
  const box = useRef<HTMLDivElement>(null)
  const [dragging, setDragging] = useState<Dragging | null>(null)
  // A drag ends with a click on whatever is under the pointer: that click must not select a row
  const justDragged = useRef(false)
  const scale = timeScaleOf(routes)
  const span = scale.end - scale.start
  const plotWidth = WIDTH - LABEL_WIDTH - 8
  const x = (seconds: number) => LABEL_WIDTH + ((seconds - scale.start) / span) * plotWidth
  const secondsAt = (left: number) => scale.start + ((left - LABEL_WIDTH) / plotWidth) * span
  const height = AXIS_HEIGHT + routes.length * ROW_HEIGHT + 4

  const toSchedule = (event: ReactPointerEvent): { x: number; y: number } => {
    const matrix = svg.current?.getScreenCTM()
    if (!svg.current || !matrix) {
      return { x: 0, y: 0 }
    }
    const point = new DOMPoint(event.clientX, event.clientY).matrixTransform(matrix.inverse())
    return { x: point.x, y: point.y }
  }
  // Pixels inside the scrolling box, so the label stays by the pointer when the schedule is scrolled sideways
  const toBox = (event: ReactPointerEvent): { px: number; py: number } => {
    const element = box.current
    if (!element) {
      return { px: 0, py: 0 }
    }
    const rect = element.getBoundingClientRect()
    return { px: event.clientX - rect.left + element.scrollLeft, py: event.clientY - rect.top }
  }
  const rowAt = (y: number): number | null => {
    const row = Math.floor((y - AXIS_HEIGHT) / ROW_HEIGHT)
    return row >= 0 && row < routes.length ? row : null
  }

  const press = (event: ReactPointerEvent, visitId: string) => {
    if (!drag || event.button !== 0) {
      return
    }
    const at = toSchedule(event)
    svg.current?.setPointerCapture(event.pointerId)
    setDragging({ visitId, startX: at.x, startY: at.y, x: at.x, y: at.y, ...toBox(event), moved: false })
  }
  const move = (event: ReactPointerEvent) => {
    if (!dragging) {
      return
    }
    const at = toSchedule(event)
    const moved = dragging.moved || Math.hypot(at.x - dragging.startX, at.y - dragging.startY) > DRAG_THRESHOLD
    if (moved && !dragging.moved) {
      drag?.onStart(dragging.visitId)
    }
    setDragging({ ...dragging, x: at.x, y: at.y, ...toBox(event), moved })
  }
  const release = (event: ReactPointerEvent) => {
    if (!dragging) {
      return
    }
    svg.current?.releasePointerCapture(event.pointerId)
    if (dragging.moved) {
      justDragged.current = true
      const row = rowAt(dragging.y)
      drag?.onEnd(dragging.visitId, row === null ? null : { view: routes[row], seconds: secondsAt(dragging.x) })
    }
    setDragging(null)
  }
  const cancel = () => {
    if (dragging?.moved) {
      drag?.onEnd(dragging.visitId, null)
    }
    setDragging(null)
  }

  const ghost = dragging?.moved ? ghostOf(dragging, routes, rowAt(dragging.y), secondsAt(dragging.x)) : null
  const hint =
    dragging?.moved && ghost && drag?.hint
      ? drag.hint(
          dragging.visitId,
          ghost.row === null ? null : { view: routes[ghost.row], seconds: secondsAt(dragging.x) },
        )
      : null
  // Near the right edge the label goes to the left of the pointer so it is not cut
  const hintOnLeft = dragging !== null && box.current !== null && dragging.px - box.current.scrollLeft > box.current.clientWidth - 280

  return (
    <div ref={box} className={dragging?.moved ? 'gantt dragging' : 'gantt'}>
      <svg
        ref={svg}
        viewBox={`0 0 ${WIDTH} ${height}`}
        width="100%"
        role="img"
        aria-label={tr('Horario de cada ruta', 'Schedule of each route')}
        preserveAspectRatio="xMinYMin meet"
        onPointerMove={move}
        onPointerUp={release}
        onPointerCancel={cancel}
        onClickCapture={(event) => {
          if (justDragged.current) {
            justDragged.current = false
            event.stopPropagation()
          }
        }}
      >
        {scale.ticks.map((tick, index) => (
          <g key={tick}>
            <line x1={x(tick)} x2={x(tick)} y1={AXIS_HEIGHT - 4} y2={height} className="gantt-grid" />
            {/* The last hour sits on the right edge: align it to the end so it is not cut */}
            <text
              x={x(tick)}
              y={AXIS_HEIGHT - 8}
              textAnchor={index === scale.ticks.length - 1 ? 'end' : 'middle'}
              className="gantt-tick"
            >
              {clock(tick)}
            </text>
          </g>
        ))}
        {routes.map((view, row) => {
          const top = AXIS_HEIGHT + row * ROW_HEIGHT
          const isSelected = selected === view.route.vehicleId
          const dimmed = selected !== null && !isSelected && !dragging?.moved
          return (
            <g
              key={view.route.vehicleId}
              className={dimmed ? 'gantt-row dimmed' : 'gantt-row'}
              onClick={() => onSelect(isSelected ? null : view.route.vehicleId)}
            >
              <rect
                x={0}
                y={top}
                width={WIDTH}
                height={ROW_HEIGHT}
                className={isSelected || ghost?.row === row ? 'gantt-band selected' : 'gantt-band'}
              />
              <circle cx={10} cy={top + ROW_HEIGHT / 2} r={5} fill={view.color} />
              <text x={22} y={top + ROW_HEIGHT / 2 + 4} className="gantt-label">
                {truncate(view.shift?.vehicleName ?? tr('Vehículo', 'Vehicle'), 22)}
              </text>
              {view.shift && (
                <rect
                  x={x(secondsOf(view.shift.starts))}
                  y={top + 8}
                  width={Math.max(0, x(secondsOf(view.shift.ends)) - x(secondsOf(view.shift.starts)))}
                  height={ROW_HEIGHT - 16}
                  className="gantt-shift"
                >
                  <title>
                    Turno {clock(secondsOf(view.shift.starts))}–{clock(secondsOf(view.shift.ends))}
                  </title>
                </rect>
              )}
              <line
                x1={x(view.route.leavesAt)}
                x2={x(view.route.returnsAt)}
                y1={top + ROW_HEIGHT / 2}
                y2={top + ROW_HEIGHT / 2}
                stroke={view.color}
                strokeWidth={2}
              >
                <title>
                  Sale {clock(view.route.leavesAt)} · vuelve {clock(view.route.returnsAt)}
                </title>
              </line>
              {view.stops.map(({ stop, visit, sequence }) => {
                const lifted = dragging?.moved && dragging.visitId === visit.id
                return (
                  <g key={stop.visitId}>
                    {stop.waitSeconds > 0 && (
                      <rect
                        x={x(stop.arrivesAt)}
                        y={top + 11}
                        width={Math.max(1, x(stop.serviceStartsAt) - x(stop.arrivesAt))}
                        height={ROW_HEIGHT - 22}
                        className="gantt-wait"
                      />
                    )}
                    <rect
                      x={x(stop.serviceStartsAt)}
                      y={top + 7}
                      width={Math.max(3, x(stop.departsAt) - x(stop.serviceStartsAt))}
                      height={ROW_HEIGHT - 14}
                      rx={2}
                      fill={view.color}
                      className={[
                        'gantt-stop',
                        stop.lateSeconds > 0 ? 'late' : '',
                        drag ? 'draggable' : '',
                        lifted ? 'lifted' : '',
                      ]
                        .filter(Boolean)
                        .join(' ')}
                      onPointerDown={(event) => press(event, visit.id)}
                    >
                      <title>
                        {tr(
                          `${sequence}. ${visit.customerName}\nLlega ${clock(stop.arrivesAt)}, atiende ${clock(stop.serviceStartsAt)}–${clock(stop.departsAt)}`,
                          `${sequence}. ${visit.customerName}\nArrives ${clock(stop.arrivesAt)}, served ${clock(stop.serviceStartsAt)}–${clock(stop.departsAt)}`,
                        )}
                        {stop.waitSeconds > 0 ? `\n${tr('Espera', 'Waits')} ${duration(stop.waitSeconds)}` : ''}
                        {stop.lateSeconds > 0 ? `\n${tr('Tarde', 'Late')} ${duration(stop.lateSeconds)}` : ''}
                        {drag ? tr('\nArrástrala a otra hora u otro camión para moverla', '\nDrag it to another time or truck to move it') : ''}
                      </title>
                    </rect>
                  </g>
                )
              })}
            </g>
          )
        })}
        {ghost && (
          <g className="gantt-ghost" pointerEvents="none">
            {ghost.insertAt !== null && ghost.row !== null && (
              <rect
                x={x(ghost.insertAt) - 1.5}
                y={AXIS_HEIGHT + ghost.row * ROW_HEIGHT + 3}
                width={3}
                height={ROW_HEIGHT - 6}
                rx={1.5}
                className="gantt-insert"
              />
            )}
            <rect
              x={dragging!.x - ghost.width / 2}
              y={dragging!.y - (ROW_HEIGHT - 14) / 2}
              width={ghost.width}
              height={ROW_HEIGHT - 14}
              rx={2}
              fill={ghost.color}
              className="gantt-dragged"
            />
            {ghost.row !== null && !hint && (
              <text x={dragging!.x + ghost.width / 2 + 6} y={dragging!.y + 4} className="gantt-drop-label">
                {tr(`${ghost.position + 1}.ª parada`, `stop ${ghost.position + 1}`)}
              </text>
            )}
          </g>
        )}
      </svg>
      {hint && dragging && (
        <div
          className="drag-hint"
          data-tone={hint.tone}
          aria-hidden="true"
          style={{
            transform: `translate(${dragging.px + (hintOnLeft ? -14 : 14)}px, ${dragging.py + 14}px)${hintOnLeft ? ' translateX(-100%)' : ''}`,
          }}
        >
          <strong>{hint.title}</strong>
          {hint.detail && <span>{hint.detail}</span>}
        </div>
      )}
      <p className="legend muted">
        <span className="swatch shift" /> {tr('Turno', 'Shift')} <span className="swatch wait" /> {tr('Espera', 'Wait')}{' '}
        <span className="swatch late" /> {tr('Llega tarde', 'Arrives late')} ·{' '}
        {tr('Clic en una fila para ver solo esa ruta.', 'Click a row to see only that route.')}
        {drag
          ? tr(
              ' Arrastra una parada a otra hora o a otro camión para moverla.',
              ' Drag a stop to another time or truck to move it.',
            )
          : ''}
      </p>
    </div>
  )
}

/** What follows the pointer while dragging, and the gap it would go into in the row under it. */
function ghostOf(dragging: Dragging, routes: RouteView[], row: number | null, seconds: number) {
  const origin = routes.flatMap((view) => view.stops.map((entry) => ({ view, ...entry }))).find(
    (entry) => entry.visit.id === dragging.visitId,
  )
  const width = origin ? Math.max(8, Math.min(60, (origin.stop.departsAt - origin.stop.serviceStartsAt) / 60)) : 16
  if (row === null) {
    return { row, width, color: origin?.view.color ?? 'var(--muted)', position: 0, insertAt: null }
  }
  const view = routes[row]
  const others = view.stops.filter(({ visit }) => visit.id !== dragging.visitId)
  const position = scheduleGap(view, dragging.visitId, seconds)
  const insertAt = position === 0 ? view.route.leavesAt : others[position - 1].stop.departsAt
  return { row, width, color: origin?.view.color ?? view.color, position, insertAt }
}

function truncate(text: string, length: number): string {
  return text.length > length ? `${text.slice(0, length - 1)}…` : text
}
