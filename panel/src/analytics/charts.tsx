import { useLayoutEffect, useRef, useState, type ReactNode } from 'react'
import type { AnalyticsDay } from '../api/types'
import { addDays, integer } from '../lib/format'
import { daysIn, niceTicks, percent, type Period } from './period'
import { language, tr } from '../lib/i18n'

const MONTHS = ['ene', 'feb', 'mar', 'abr', 'may', 'jun', 'jul', 'ago', 'sep', 'oct', 'nov', 'dic']
const MONTHS_EN = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

/** "13 nov", or "Nov 13" in English */
export function dayLabel(iso: string): string {
  const [, month, day] = iso.split('-').map(Number)
  return language === 'en' ? `${MONTHS_EN[month - 1]} ${day}` : `${day} ${MONTHS[month - 1]}`
}

/** Every day of the period, those without routes as null, so the time axis has no holes. */
export function everyDay(period: Period, days: AnalyticsDay[]): { date: string; day: AnalyticsDay | null }[] {
  const byDate = new Map(days.map((day) => [day.date, day]))
  return Array.from({ length: daysIn(period) }, (_, index) => {
    const date = addDays(period.from, index)
    return { date, day: byDate.get(date) ?? null }
  })
}

/** The width of an element, following it as the page resizes. */
function useWidth() {
  const ref = useRef<HTMLDivElement>(null)
  const [width, setWidth] = useState(0)
  useLayoutEffect(() => {
    const element = ref.current
    if (!element) {
      return
    }
    setWidth(element.clientWidth)
    const observer = new ResizeObserver(([entry]) => setWidth(entry.contentRect.width))
    observer.observe(element)
    return () => observer.disconnect()
  }, [])
  return [ref, width] as const
}

export interface Series {
  key: string
  label: string
  /** 1 or 2: the categorical slot, fixed per meaning so it never repaints */
  slot: 1 | 2
}

export function Legend({ series }: { series: Series[] }) {
  return (
    <ul className="chart-legend">
      {series.map((item) => (
        <li key={item.key}>
          <span className={`chart-swatch slot-${item.slot}`} aria-hidden />
          {item.label}
        </li>
      ))}
    </ul>
  )
}

const HEIGHT = 220
const MARGIN = { top: 12, right: 12, bottom: 26, left: 40 }

/** Which day labels fit under the axis without touching: about one every 56 px. */
function labelEvery(count: number, plotWidth: number) {
  return Math.max(1, Math.ceil(count / Math.max(1, Math.floor(plotWidth / 56))))
}

function Tooltip({ x, y, width, children }: { x: number; y: number; width: number; children: ReactNode }) {
  // Keep it inside the chart: to the right of the point, or to its left near the edge
  const left = x > width - 190 ? x - 12 : x + 12
  return (
    <div
      className="chart-tooltip"
      role="status"
      style={{ left, top: y, transform: x > width - 190 ? 'translateX(-100%)' : undefined }}
    >
      {children}
    </div>
  )
}

/** A column whose top corners are rounded and whose base stays square on the axis. */
function topRounded(x: number, y: number, width: number, height: number, radius: number) {
  const r = Math.min(radius, width / 2, height)
  return `M${x},${y + height}V${y + r}Q${x},${y} ${x + r},${y}H${x + width - r}Q${x + width},${y} ${x + width},${y + r}V${y + height}Z`
}

/** Delivered and not delivered per day, stacked: the column is every visit of the day. */
export function DeliveriesChart({ period, days }: { period: Period; days: AnalyticsDay[] }) {
  const [ref, width] = useWidth()
  const [hover, setHover] = useState<number | null>(null)
  const points = everyDay(period, days)
  const plotWidth = Math.max(0, width - MARGIN.left - MARGIN.right)
  const plotHeight = HEIGHT - MARGIN.top - MARGIN.bottom
  const ticks = niceTicks(Math.max(1, ...points.map((point) => (point.day?.delivered ?? 0) + (point.day?.failed ?? 0))))
  const top = ticks[ticks.length - 1]
  const band = points.length ? plotWidth / points.length : 0
  const barWidth = Math.max(2, Math.min(24, band * 0.62))
  const scaleY = (value: number) => (value / top) * plotHeight
  const every = labelEvery(points.length, plotWidth)
  const hovered = hover === null ? null : points[hover]

  return (
    <div className="chart" ref={ref} onMouseLeave={() => setHover(null)}>
      {width > 0 && (
        <svg width={width} height={HEIGHT} role="img" aria-label={tr('Entregadas y no entregadas por día', 'Delivered and not delivered per day')}>
          <g transform={`translate(${MARGIN.left},${MARGIN.top})`}>
            {ticks.map((tick) => (
              <g key={tick} transform={`translate(0,${plotHeight - scaleY(tick)})`}>
                <line className="chart-grid" x1={0} x2={plotWidth} />
                <text className="chart-tick" x={-8} dy="0.32em" textAnchor="end">
                  {integer(tick)}
                </text>
              </g>
            ))}
            {points.map((point, index) => {
              const delivered = point.day?.delivered ?? 0
              const failed = point.day?.failed ?? 0
              const x = index * band + (band - barWidth) / 2
              const deliveredHeight = scaleY(delivered)
              const failedHeight = scaleY(failed)
              // A 2 px surface gap between the two parts of a column
              const gap = delivered > 0 && failed > 0 ? 2 : 0
              return (
                <g key={point.date} className={hover !== null && hover !== index ? 'chart-dim' : undefined}>
                  {delivered > 0 && (
                    <path
                      className="chart-fill slot-1"
                      d={
                        failed > 0
                          ? `M${x},${plotHeight}V${plotHeight - deliveredHeight}H${x + barWidth}V${plotHeight}Z`
                          : topRounded(x, plotHeight - deliveredHeight, barWidth, deliveredHeight, 4)
                      }
                    />
                  )}
                  {failed > 0 && (
                    <path
                      className="chart-fill slot-2"
                      d={topRounded(
                        x,
                        plotHeight - deliveredHeight - failedHeight,
                        barWidth,
                        Math.max(0, failedHeight - gap),
                        4,
                      )}
                    />
                  )}
                </g>
              )
            })}
            <line className="chart-axis" x1={0} x2={plotWidth} y1={plotHeight} y2={plotHeight} />
            {points.map((point, index) =>
              index % every === 0 ? (
                <text
                  key={point.date}
                  className="chart-tick"
                  x={index * band + band / 2}
                  y={plotHeight + 18}
                  textAnchor="middle"
                >
                  {dayLabel(point.date)}
                </text>
              ) : null,
            )}
            {/* Hit targets: the whole band of each day, taller and wider than its column */}
            {points.map((point, index) => (
              <rect
                key={point.date}
                x={index * band}
                width={band}
                y={0}
                height={plotHeight}
                fill="transparent"
                onMouseEnter={() => setHover(index)}
              />
            ))}
          </g>
        </svg>
      )}
      {hovered && hover !== null && (
        <Tooltip x={MARGIN.left + hover * band + band / 2} y={MARGIN.top} width={width}>
          <strong>{dayLabel(hovered.date)}</strong>
          {hovered.day ? (
            <dl>
              <dt>
                <span className="chart-swatch slot-1" aria-hidden />
                {tr('Entregadas', 'Delivered')}
              </dt>
              <dd>{integer(hovered.day.delivered)}</dd>
              <dt>
                <span className="chart-swatch slot-2" aria-hidden />
                {tr('No entregadas', 'Not delivered')}
              </dt>
              <dd>{integer(hovered.day.failed)}</dd>
              <dt>{tr('Rutas', 'Routes')}</dt>
              <dd>{integer(hovered.day.routes)}</dd>
            </dl>
          ) : (
            <p>{tr('Sin rutas', 'No routes')}</p>
          )}
        </Tooltip>
      )}
    </div>
  )
}

const RATE_SERIES: (Series & { pick: (day: AnalyticsDay) => number | null })[] = [
  { key: 'onTime', label: tr('A tiempo', 'On time'), slot: 1, pick: (day) => day.onTimeRate },
  { key: 'otif', label: 'OTIF', slot: 2, pick: (day) => day.otifRate },
]

export const PUNCTUALITY_SERIES: Series[] = RATE_SERIES

/** On-time and OTIF rates per day, from 0 to 100 %, with a gap on the days without deliveries. */
export function PunctualityChart({ period, days }: { period: Period; days: AnalyticsDay[] }) {
  const [ref, width] = useWidth()
  const [hover, setHover] = useState<number | null>(null)
  const points = everyDay(period, days)
  // Room on the right for the series names at the end of their lines
  const right = 64
  const plotWidth = Math.max(0, width - MARGIN.left - right)
  const plotHeight = HEIGHT - MARGIN.top - MARGIN.bottom
  const step = points.length > 1 ? plotWidth / (points.length - 1) : 0
  const xOf = (index: number) => (points.length > 1 ? index * step : plotWidth / 2)
  const yOf = (rate: number) => plotHeight - rate * plotHeight
  const every = labelEvery(points.length, plotWidth)

  const lines = RATE_SERIES.map((series) => {
    const values = points.map((point) => (point.day ? series.pick(point.day) : null))
    let path = ''
    values.forEach((value, index) => {
      if (value === null) {
        return
      }
      path += `${index > 0 && values[index - 1] !== null ? 'L' : 'M'}${xOf(index)},${yOf(value)}`
    })
    // Days with no neighbour draw no segment, so they get a dot of their own
    const lonely = values.flatMap((value, index) =>
      value !== null && values[index - 1] == null && values[index + 1] == null ? [index] : [],
    )
    let last = -1
    values.forEach((value, index) => {
      if (value !== null) {
        last = index
      }
    })
    return { series, values, path, lonely, last }
  })

  const pick = (clientX: number, element: SVGRectElement) => {
    const x = clientX - element.getBoundingClientRect().left
    setHover(points.length > 1 ? Math.max(0, Math.min(points.length - 1, Math.round(x / step))) : 0)
  }
  const hovered = hover === null ? null : points[hover]

  // Keep the two end labels from sitting on top of each other
  const ends = lines.filter((line) => line.last >= 0).map((line) => ({ line, y: yOf(line.values[line.last]!) }))
  if (ends.length === 2 && Math.abs(ends[0].y - ends[1].y) < 14) {
    const middle = (ends[0].y + ends[1].y) / 2
    const [upper, lower] = ends[0].y <= ends[1].y ? [ends[0], ends[1]] : [ends[1], ends[0]]
    upper.y = middle - 7
    lower.y = middle + 7
  }

  return (
    <div className="chart" ref={ref} onMouseLeave={() => setHover(null)}>
      {width > 0 && (
        <svg width={width} height={HEIGHT} role="img" aria-label={tr('Porcentaje a tiempo y OTIF por día', 'On-time and OTIF rate per day')}>
          <g transform={`translate(${MARGIN.left},${MARGIN.top})`}>
            {[0, 0.25, 0.5, 0.75, 1].map((tick) => (
              <g key={tick} transform={`translate(0,${yOf(tick)})`}>
                <line className={tick === 0 ? 'chart-axis' : 'chart-grid'} x1={0} x2={plotWidth} />
                <text className="chart-tick" x={-8} dy="0.32em" textAnchor="end">
                  {tick * 100} %
                </text>
              </g>
            ))}
            {points.map((point, index) =>
              index % every === 0 ? (
                <text key={point.date} className="chart-tick" x={xOf(index)} y={plotHeight + 18} textAnchor="middle">
                  {dayLabel(point.date)}
                </text>
              ) : null,
            )}
            {hover !== null && <line className="chart-crosshair" x1={xOf(hover)} x2={xOf(hover)} y1={0} y2={plotHeight} />}
            {lines.map(({ series, values, path, lonely, last }) => (
              <g key={series.key}>
                <path className={`chart-line slot-${series.slot}`} d={path} />
                {lonely.map((index) => (
                  <circle key={index} className={`chart-dot slot-${series.slot}`} cx={xOf(index)} cy={yOf(values[index]!)} r={4} />
                ))}
                {last >= 0 && (
                  <circle className={`chart-dot slot-${series.slot}`} cx={xOf(last)} cy={yOf(values[last]!)} r={4} />
                )}
                {hover !== null && values[hover] !== null && (
                  <circle className={`chart-dot slot-${series.slot}`} cx={xOf(hover)} cy={yOf(values[hover]!)} r={5} />
                )}
              </g>
            ))}
            {ends.map(({ line, y }) => (
              <text key={line.series.key} className="chart-end-label" x={xOf(line.last) + 10} y={y} dy="0.32em">
                {line.series.label}
              </text>
            ))}
            <rect
              x={0}
              y={0}
              width={plotWidth}
              height={plotHeight}
              fill="transparent"
              onMouseMove={(event) => pick(event.clientX, event.currentTarget)}
            />
          </g>
        </svg>
      )}
      {hovered && hover !== null && (
        <Tooltip x={MARGIN.left + xOf(hover)} y={MARGIN.top} width={width}>
          <strong>{dayLabel(hovered.date)}</strong>
          {hovered.day && hovered.day.delivered > 0 ? (
            <dl>
              {RATE_SERIES.map((series) => (
                <div key={series.key} className="chart-tooltip-row">
                  <dt>
                    <span className={`chart-swatch slot-${series.slot}`} aria-hidden />
                    {series.label}
                  </dt>
                  <dd>{percent(series.pick(hovered.day!))}</dd>
                </div>
              ))}
            </dl>
          ) : (
            <p>{tr('Sin entregas', 'No deliveries')}</p>
          )}
        </Tooltip>
      )}
    </div>
  )
}

/** Horizontal bars, the biggest first; the label and value stay in text color. */
export function BarList({ rows, total }: { rows: { key: string; label: string; count: number }[]; total: number }) {
  const max = Math.max(1, ...rows.map((row) => row.count))
  return (
    <ul className="bar-list">
      {rows.map((row) => (
        <li key={row.key} title={`${row.label}: ${integer(row.count)}`}>
          <span className="bar-list-label">{row.label}</span>
          <span className="bar-list-track" aria-hidden>
            <span className="bar-list-bar" style={{ width: `${(row.count / max) * 100}%` }} />
          </span>
          <span className="bar-list-value">
            {integer(row.count)}
            <small>{total > 0 ? percent(row.count / total) : ''}</small>
          </span>
        </li>
      ))}
    </ul>
  )
}
