import { useQuery } from '@tanstack/react-query'
import {
  ChartColumn,
  CircleSlash,
  Clock,
  PackageCheck,
  PackageX,
  Route,
  Star,
  Store,
  Timer,
  Truck,
  Users,
  Wallet,
} from 'lucide-react'
import { useMemo, useState } from 'react'
import { useSearchParams } from 'react-router'
import { analytics } from '../api/endpoints'
import type { AnalyticsSummary, CustomerResult, DriverResult, HeatKind } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { DownloadButton } from '../components/DownloadButton'
import { DateInput } from '../components/pickers'
import { EmptyState, ErrorMessage, PageHeader, Skeleton, StatCard } from '../components/ui'
import { addDays, co2, integer, money, shortDate, today } from '../lib/format'
import { FAILURE_REASONS } from '../lib/labels'
import { BarList, dayLabel, DeliveriesChart, everyDay, Legend, PUNCTUALITY_SERIES, PunctualityChart } from './charts'
import { HeatmapCard } from './HeatmapCard'
import { DemandSuggestions } from './DemandSuggestions'
import { LocationSuggestions } from './LocationSuggestions'
import { ServiceTimeSuggestions } from './ServiceTimeSuggestions'
import { TrafficSuggestions } from './TrafficSuggestions'
import { ZoneResults } from './ZoneResults'
import { daysIn, delay, km, MAX_DAYS, minutes, percent, periodFrom, preset, presetOf, PRESETS, type Period } from './period'
import './results.css'
import { locale, tr } from '../lib/i18n'

const XLSX = 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'

const reason = (code: string | null) => (code ? (FAILURE_REASONS[code] ?? code) : '—')

const driverHelper = columnHelper<DriverResult>()

const DRIVER_COLUMNS = driverHelper.columns([
  driverHelper.accessor('driverName', { header: tr('Chofer', 'Driver'), cell: (info) => <strong>{info.getValue()}</strong> }),
  driverHelper.accessor('routes', { header: tr('Rutas', 'Routes'), cell: (info) => integer(info.getValue()), meta: { align: 'end' } }),
  driverHelper.accessor('visited', { header: tr('Visitas', 'Visits'), cell: (info) => integer(info.getValue()), meta: { align: 'end' } }),
  driverHelper.accessor('onTimeRate', {
    header: tr('A tiempo', 'On time'),
    cell: (info) => percent(info.getValue()),
    meta: { align: 'end' },
  }),
  driverHelper.accessor('otifRate', { header: 'OTIF', cell: (info) => percent(info.getValue()), meta: { align: 'end' } }),
  driverHelper.accessor('failed', {
    header: tr('No entregadas', 'Not delivered'),
    cell: (info) =>
      info.getValue() > 0 ? (
        <span>
          {integer(info.getValue())} <small className="muted">({percent(info.row.original.failureRate)})</small>
        </span>
      ) : (
        '0'
      ),
    meta: { align: 'end' },
  }),
  driverHelper.accessor('averageDelayMinutes', {
    header: tr('Desfase', 'Offset'),
    cell: (info) => delay(info.getValue()),
    meta: { align: 'end' },
  }),
  driverHelper.accessor((row) => row.eta.accurateRate, {
    id: 'eta',
    header: tr('ETA acertada', 'ETA accuracy'),
    cell: (info) => percent(info.getValue()),
    meta: { align: 'end' },
  }),
  driverHelper.display({
    id: 'km',
    header: tr('Km recorridos', 'Km driven'),
    cell: (info) => {
      const row = info.row.original
      return row.drivenKm > 0 ? (
        <span>
          {km(row.drivenKm)}
          {row.kmDeviation !== null && (
            <small className="muted"> ({signedPercent(row.kmDeviation)})</small>
          )}
        </span>
      ) : (
        <span className="muted">{tr('Sin medir', 'Not measured')}</span>
      )
    },
    meta: { align: 'end' },
  }),
  driverHelper.accessor('utilization', {
    header: tr('Carga', 'Load'),
    cell: (info) => percent(info.getValue()),
    meta: { align: 'end' },
  }),
  driverHelper.accessor('ratingAverage', {
    header: tr('Calificación', 'Rating'),
    cell: (info) => rating(info.getValue(), info.row.original.ratings),
    meta: { align: 'end' },
  }),
])

const customerHelper = columnHelper<CustomerResult>()

const CUSTOMER_COLUMNS = customerHelper.columns([
  customerHelper.accessor('customerName', {
    header: tr('Cliente', 'Customer'),
    cell: (info) => (
      <div className="results-customer">
        <strong>{info.getValue()}</strong>
        {info.row.original.customerCode && <span className="mono muted">{info.row.original.customerCode}</span>}
      </div>
    ),
  }),
  customerHelper.accessor('visited', { header: tr('Visitas', 'Visits'), cell: (info) => integer(info.getValue()), meta: { align: 'end' } }),
  customerHelper.accessor('failed', {
    header: tr('No entregadas', 'Not delivered'),
    cell: (info) => integer(info.getValue()),
    meta: { align: 'end' },
  }),
  customerHelper.accessor('late', { header: tr('Tarde', 'Late'), cell: (info) => integer(info.getValue()), meta: { align: 'end' } }),
  customerHelper.accessor('topFailureReason', { header: tr('Motivo más común', 'Most common reason'), cell: (info) => reason(info.getValue()) }),
  customerHelper.display({
    id: 'service',
    header: tr('Tiempo en el lugar', 'Time on site'),
    cell: (info) => {
      const row = info.row.original
      if (row.averageServiceMinutes === null) {
        return <span className="muted">—</span>
      }
      return (
        <span>
          {Math.round(row.averageServiceMinutes)} min{' '}
          <small className="muted">({tr('plan', 'plan')} {Math.round(row.plannedServiceMinutes)})</small>
        </span>
      )
    },
    meta: { align: 'end' },
  }),
  customerHelper.accessor('lastVisit', {
    header: tr('Última visita', 'Last visit'),
    cell: (info) => (info.getValue() ? dayLabel(info.getValue()!) : '—'),
    meta: { align: 'end' },
  }),
])

function signedPercent(rate: number): string {
  const rounded = Math.round(rate * 100)
  return rounded === 0
    ? tr('igual al plan', 'same as plan')
    : `${rounded > 0 ? '+' : '−'}${Math.abs(rounded)} % vs plan`
}

function rating(average: number | null, count: number) {
  return average === null ? (
    <span className="muted">—</span>
  ) : (
    <span>
      {average.toLocaleString(locale, { maximumFractionDigits: 1, minimumFractionDigits: 1 })}{' '}
      <small className="muted">({integer(count)})</small>
    </span>
  )
}

// How many problem places show before "Ver todos"
const CUSTOMER_PREVIEW = 12

/** Results of a period: punctuality, failures, kilometers, cost, where it happened, by driver and by customer. */
export function ResultsPage() {
  const [params, setParams] = useSearchParams()
  const period = periodFrom(params)
  const [kind, setKind] = useState<HeatKind>('DELIVERIES')
  const [allCustomers, setAllCustomers] = useState(false)

  const choose = (next: Period) => {
    const fixed = periodFrom(new URLSearchParams({ desde: next.from, hasta: next.to }))
    setParams(
      (current) => {
        current.set('desde', fixed.from)
        current.set('hasta', fixed.to)
        return current
      },
      { replace: true },
    )
  }

  const summary = useQuery({
    queryKey: ['analytics', 'summary', period.from, period.to],
    queryFn: () => analytics.summary(period.from, period.to),
    placeholderData: (previous) => previous,
  })
  const drivers = useQuery({
    queryKey: ['analytics', 'drivers', period.from, period.to],
    queryFn: () => analytics.drivers(period.from, period.to),
    placeholderData: (previous) => previous,
  })
  const customers = useQuery({
    queryKey: ['analytics', 'customers', period.from, period.to],
    queryFn: () => analytics.customers(period.from, period.to),
    placeholderData: (previous) => previous,
  })

  const problemCustomers = useMemo(
    () => (customers.data ?? []).filter((customer) => customer.failed > 0 || customer.late > 0),
    [customers.data],
  )
  const shownCustomers = allCustomers ? (customers.data ?? []) : problemCustomers.slice(0, CUSTOMER_PREVIEW)
  const active = presetOf(period)
  const data = summary.data
  const nothing = data !== undefined && data.kpis.routes === 0

  return (
    <div className="page results-page">
      <PageHeader
        eyebrow={tr('Análisis', 'Analysis')}
        title={tr('Resultados', 'Results')}
        description={`${shortDate(period.from)} – ${shortDate(period.to)} · ${daysIn(period)} ${
          daysIn(period) === 1 ? tr('día', 'day') : tr('días', 'days')
        }`}
        actions={
          <DownloadButton
            path={analytics.exportPath(period.from, period.to)}
            name={tr(`resultados-${period.from}-a-${period.to}.xlsx`, `results-${period.from}-to-${period.to}.xlsx`)}
            label={tr('Descargar Excel', 'Download Excel')}
            accept={XLSX}
          />
        }
      />

      <div className="results-filters" role="group" aria-label={tr('Periodo', 'Period')}>
        <div className="segmented">
          {PRESETS.map((entry) => (
            <button
              key={entry.id}
              type="button"
              aria-pressed={active === entry.id}
              onClick={() => choose(preset(entry.id))}
            >
              {entry.label}
            </button>
          ))}
        </div>
        <div className="results-range">
          <DateInput
            value={period.from}
            max={period.to}
            min={addDays(period.to, -(MAX_DAYS - 1))}
            onChange={(from) => choose({ from, to: period.to })}
            showRelative={false}
          />
          <span aria-hidden>{tr('a', 'to')}</span>
          <DateInput
            value={period.to}
            min={period.from}
            max={addDays(today(), 7)}
            onChange={(to) =>
              choose({ from: daysIn({ from: period.from, to }) > MAX_DAYS ? addDays(to, -(MAX_DAYS - 1)) : period.from, to })
            }
            showRelative={false}
          />
        </div>
        {summary.isFetching && data && <span className="muted results-refreshing">{tr('Actualizando…', 'Updating…')}</span>}
      </div>

      {summary.error && <ErrorMessage error={summary.error} />}

      <Kpis summary={data} />

      {nothing ? (
        <section className="card">
          <EmptyState icon={ChartColumn} title={tr('Sin rutas en este periodo', 'No routes in this period')}>
            {tr(
              'Los resultados aparecen en cuanto se publican y cierran rutas. Elige otro periodo o revisa la planificación.',
              'Results show up as soon as routes are published and closed. Choose another period or check the planning.',
            )}
          </EmptyState>
        </section>
      ) : (
        <>
          <div className="results-grid">
            <section className="card flush">
              <div className="card-header">
                <div>
                  <h2>
                    <ChartColumn /> {tr('Entregas por día', 'Deliveries per day')}
                  </h2>
                  <p>{tr('Cada columna son las visitas cerradas del día.', 'Each column is the day’s closed visits.')}</p>
                </div>
              </div>
              <div className="card-body">
                <Legend
                  series={[
                    { key: 'delivered', label: tr('Entregadas', 'Delivered'), slot: 1 },
                    { key: 'failed', label: tr('No entregadas', 'Not delivered'), slot: 2 },
                  ]}
                />
                {data ? <DeliveriesChart period={period} days={data.days} /> : <Skeleton height={220} />}
              </div>
            </section>
            <section className="card flush">
              <div className="card-header">
                <div>
                  <h2>
                    <Clock /> {tr('Puntualidad por día', 'Punctuality per day')}
                  </h2>
                  <p>
                    {tr(
                      'A tiempo: dentro del horario del cliente. OTIF: además, completa.',
                      'On time: within the customer’s window. OTIF: also complete.',
                    )}
                  </p>
                </div>
              </div>
              <div className="card-body">
                <Legend series={PUNCTUALITY_SERIES} />
                {data ? <PunctualityChart period={period} days={data.days} /> : <Skeleton height={220} />}
              </div>
            </section>
          </div>
          {data && <DaysTable period={period} summary={data} />}

          <div className="results-grid wide-left">
            <HeatmapCard period={period} kind={kind} onKind={setKind} />
            <section className="card flush">
              <div className="card-header">
                <div>
                  <h2>
                    <CircleSlash /> {tr('Por qué no se entregó', 'Why it was not delivered')}
                  </h2>
                  <p>
                    {data
                      ? tr(`${integer(data.kpis.failed)} visitas sin entregar.`, `${integer(data.kpis.failed)} visits not delivered.`)
                      : tr('Motivos que reportó el chofer.', 'Reasons the driver reported.')}
                  </p>
                </div>
              </div>
              <div className="card-body">
                {!data ? (
                  <Skeleton height={160} />
                ) : data.failureReasons.length === 0 ? (
                  <p className="muted">{tr('Todas las visitas cerradas se entregaron.', 'Every closed visit was delivered.')}</p>
                ) : (
                  <BarList
                    total={data.kpis.failed}
                    rows={data.failureReasons.map((entry) => ({
                      key: entry.reason,
                      label: reason(entry.reason),
                      count: entry.count,
                    }))}
                  />
                )}
              </div>
            </section>
          </div>

          <section className="results-section">
            <div className="results-section-head">
              <h2>
                <Users /> {tr('Por chofer', 'By driver')}
              </h2>
              <p className="muted">
                {tr(
                  'Los que más visitaron primero. Desfase: llegada real menos la planeada.',
                  'Those with the most visits first. Offset: actual arrival minus the planned one.',
                )}
              </p>
            </div>
            {drivers.error ? (
              <ErrorMessage error={drivers.error} />
            ) : (
              <DataTable
                columns={DRIVER_COLUMNS}
                data={drivers.data ?? []}
                rowKey={(row) => row.driverId}
                loading={drivers.isPending}
                emptyIcon={Users}
                emptyTitle={tr('Sin choferes en el periodo', 'No drivers in the period')}
                empty={tr('Aparecen cuando sus rutas tienen paradas cerradas.', 'They show up when their routes have closed stops.')}
              />
            )}
          </section>

          <ZoneResults period={period} />

          <section className="results-section">
            <div className="results-section-head">
              <h2>
                <Store /> {allCustomers ? tr('Todos los clientes', 'All customers') : tr('Clientes con problemas', 'Customers with problems')}
              </h2>
              <p className="muted">
                {allCustomers
                  ? tr('Los que más visitas fallidas o tarde tuvieron primero.', 'Those with the most failed or late visits first.')
                  : tr(
                      'Lugares donde no se entregó o se llegó tarde; revisa sus horarios y tiempos de servicio.',
                      'Places where it was not delivered or arrived late; check their hours and service times.',
                    )}
              </p>
              {customers.data && (customers.data.length > shownCustomers.length || allCustomers) && (
                <button type="button" className="link" onClick={() => setAllCustomers((value) => !value)}>
                  {allCustomers
                    ? tr('Ver solo los que tuvieron problemas', 'See only those with problems')
                    : tr(`Ver todos (${integer(customers.data.length)})`, `See all (${integer(customers.data.length)})`)}
                </button>
              )}
            </div>
            {customers.error ? (
              <ErrorMessage error={customers.error} />
            ) : (
              <DataTable
                columns={CUSTOMER_COLUMNS}
                data={shownCustomers}
                rowKey={(row) => row.locationId}
                loading={customers.isPending}
                emptyIcon={Store}
                emptyTitle={allCustomers ? tr('Sin visitas en el periodo', 'No visits in the period') : tr('Ningún cliente con problemas', 'No customers with problems')}
                empty={
                  allCustomers
                    ? tr('Aparecen cuando se cierran paradas.', 'They show up when stops are closed.')
                    : tr('Todas las visitas se entregaron a tiempo.', 'Every visit was delivered on time.')
                }
              />
            )}
          </section>
        </>
      )}

      <DemandSuggestions />
      <ServiceTimeSuggestions />
      <LocationSuggestions />
      <TrafficSuggestions />
    </div>
  )
}

function Kpis({ summary }: { summary: AnalyticsSummary | undefined }) {
  const kpis = summary?.kpis
  const wait = <Skeleton width={64} height={28} />
  const currency = summary?.currency ?? 'MXN'
  return (
    <div className="stats four results-kpis">
      <StatCard
        label={tr('A tiempo', 'On time')}
        icon={Clock}
        value={kpis ? percent(kpis.onTimeRate) : wait}
        foot={
          kpis &&
          tr(
            `de ${integer(kpis.delivered)} entregadas${kpis.averageDelayMinutes !== null ? ` · desfase vs plan: ${delay(kpis.averageDelayMinutes)}` : ''}`,
            `of ${integer(kpis.delivered)} delivered${kpis.averageDelayMinutes !== null ? ` · offset vs plan: ${delay(kpis.averageDelayMinutes)}` : ''}`,
          )
        }
      />
      <StatCard
        label="OTIF"
        icon={PackageCheck}
        value={kpis ? percent(kpis.otifRate) : wait}
        foot={kpis && tr(`a tiempo y completas, de ${integer(kpis.visited)} visitas`, `on time and complete, of ${integer(kpis.visited)} visits`)}
        delay={30}
      />
      <StatCard
        label={tr('No entregadas', 'Not delivered')}
        icon={PackageX}
        value={kpis ? percent(kpis.failureRate) : wait}
        foot={
          kpis &&
          tr(
            `${integer(kpis.failed)} de ${integer(kpis.visited)} visitas${kpis.pending > 0 ? ` · ${integer(kpis.pending)} pendientes` : ''}`,
            `${integer(kpis.failed)} of ${integer(kpis.visited)} visits${kpis.pending > 0 ? ` · ${integer(kpis.pending)} pending` : ''}`,
          )
        }
        delay={60}
      />
      <StatCard
        label={tr('Precisión de ETA', 'ETA accuracy')}
        icon={Timer}
        value={kpis ? percent(kpis.eta.accurateRate) : wait}
        foot={
          kpis &&
          (kpis.eta.measured === 0
            ? tr('Se mide desde que la ruta arranca', 'Measured from when the route starts')
            : tr(
                `llegó a ±${kpis.eta.accurateMinutes} min de lo avisado · error medio ${minutes(kpis.eta.averageErrorMinutes)} en ${integer(kpis.eta.measured)} llegadas`,
                `arrived within ±${kpis.eta.accurateMinutes} min of the notice · mean error ${minutes(kpis.eta.averageErrorMinutes)} over ${integer(kpis.eta.measured)} arrivals`,
              ))
        }
        delay={90}
      />
      <StatCard
        label={tr('Km recorridos', 'Km driven')}
        icon={Route}
        value={kpis ? (kpis.measuredRoutes > 0 ? km(kpis.drivenKm) : '—') : wait}
        foot={
          kpis &&
          (kpis.measuredRoutes === 0
            ? tr(`${km(kpis.plannedKm)} planeados; falta odómetro o GPS`, `${km(kpis.plannedKm)} planned; odometer or GPS missing`)
            : tr(
                `${kpis.kmDeviation !== null ? signedPercent(kpis.kmDeviation) : ''} en ${integer(kpis.measuredRoutes)} de ${integer(kpis.routes)} rutas`,
                `${kpis.kmDeviation !== null ? signedPercent(kpis.kmDeviation) : ''} over ${integer(kpis.measuredRoutes)} of ${integer(kpis.routes)} routes`,
              )) +
            (kpis.co2Kg !== null ? ` · ${co2(kpis.co2Kg * 1_000)}` : '')
        }
        delay={120}
      />
      <StatCard
        label={tr('Costo por entrega', 'Cost per delivery')}
        icon={Wallet}
        value={kpis ? (kpis.costPerDeliveryCents === null ? '—' : money(kpis.costPerDeliveryCents, currency)) : wait}
        foot={
          kpis &&
          tr(
            `${money(kpis.costCents, currency)} en ${integer(kpis.routesCompleted)} rutas cerradas`,
            `${money(kpis.costCents, currency)} over ${integer(kpis.routesCompleted)} closed routes`,
          )
        }
        delay={150}
      />
      <StatCard
        label={tr('Carga de los camiones', 'Truck load')}
        icon={Truck}
        value={kpis ? percent(kpis.utilization) : wait}
        meter={kpis?.utilization != null ? { value: Math.min(1, kpis.utilization), max: 1 } : undefined}
        foot={kpis && tr(`promedio por ruta · ${integer(kpis.vehicles)} vehículos`, `average per route · ${integer(kpis.vehicles)} vehicles`)}
        delay={180}
      />
      <StatCard
        label={tr('Calificación', 'Rating')}
        icon={Star}
        value={
          kpis
            ? kpis.ratingAverage === null
              ? '—'
              : kpis.ratingAverage.toLocaleString(locale, { maximumFractionDigits: 1, minimumFractionDigits: 1 })
            : wait
        }
        unit={kpis?.ratingAverage != null ? tr('de 5', 'of 5') : undefined}
        foot={
          kpis &&
          (kpis.ratings === 0
            ? tr('Sin opiniones de clientes', 'No customer reviews')
            : tr(`${integer(kpis.ratings)} opiniones`, `${integer(kpis.ratings)} reviews`))
        }
        delay={210}
      />
    </div>
  )
}

/** The two charts as numbers, for reading them exactly or without color. */
function DaysTable({ period, summary }: { period: Period; summary: AnalyticsSummary }) {
  const rows = everyDay(period, summary.days).filter((point) => point.day !== null)
  if (rows.length === 0) {
    return null
  }
  return (
    <details className="results-days">
      <summary>{tr('Ver por día como tabla', 'See per day as a table')}</summary>
      <div className="table-wrap">
        <table className="data-table">
          <thead>
            <tr>
              <th scope="col">{tr('Día', 'Day')}</th>
              <th scope="col" className="num">
                {tr('Rutas', 'Routes')}
              </th>
              <th scope="col" className="num">
                {tr('Visitas', 'Visits')}
              </th>
              <th scope="col" className="num">
                {tr('Entregadas', 'Delivered')}
              </th>
              <th scope="col" className="num">
                {tr('No entregadas', 'Not delivered')}
              </th>
              <th scope="col" className="num">
                {tr('A tiempo', 'On time')}
              </th>
              <th scope="col" className="num">
                OTIF
              </th>
              <th scope="col" className="num">
                {tr('ETA acertada', 'ETA accuracy')}
              </th>
            </tr>
          </thead>
          <tbody>
            {rows.map(({ date, day }) => (
              <tr key={date}>
                <td>{shortDate(date)}</td>
                <td className="num">{integer(day!.routes)}</td>
                <td className="num">{integer(day!.visited)}</td>
                <td className="num">{integer(day!.delivered)}</td>
                <td className="num">{integer(day!.failed)}</td>
                <td className="num">{percent(day!.onTimeRate)}</td>
                <td className="num">{percent(day!.otifRate)}</td>
                <td className="num">{percent(day!.etaAccurateRate)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </details>
  )
}
