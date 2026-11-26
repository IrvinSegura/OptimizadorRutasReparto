import { useQuery } from '@tanstack/react-query'
import { MapIcon } from 'lucide-react'
import { Link } from 'react-router'
import { analytics } from '../api/endpoints'
import type { AnalyticsZone } from '../api/types'
import { columnHelper, DataTable } from '../components/DataTable'
import { ErrorMessage } from '../components/ui'
import { integer } from '../lib/format'
import { delay, percent, type Period } from './period'
import { tr } from '../lib/i18n'

const helper = columnHelper<AnalyticsZone>()

const COLUMNS = helper.columns([
  helper.accessor('name', {
    header: tr('Zona', 'Zone'),
    cell: (info) =>
      info.row.original.zoneId === null ? (
        <span className="muted">{tr('Fuera de las zonas', 'Outside the zones')}</span>
      ) : (
        <span className="zone-name">
          <span className="zone-dot" style={{ background: info.row.original.color ?? undefined }} aria-hidden />
          <strong>{info.getValue()}</strong>
        </span>
      ),
  }),
  helper.accessor('routes', { header: tr('Rutas', 'Routes'), cell: (info) => integer(info.getValue()), meta: { align: 'end' } }),
  helper.accessor('visited', { header: tr('Visitas', 'Visits'), cell: (info) => integer(info.getValue()), meta: { align: 'end' } }),
  helper.accessor('onTimeRate', { header: tr('A tiempo', 'On time'), cell: (info) => percent(info.getValue()), meta: { align: 'end' } }),
  helper.accessor('otifRate', { header: 'OTIF', cell: (info) => percent(info.getValue()), meta: { align: 'end' } }),
  helper.accessor('failed', {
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
  helper.accessor('averageDelayMinutes', {
    header: tr('Desfase', 'Offset'),
    cell: (info) => delay(info.getValue()),
    meta: { align: 'end' },
  }),
  helper.accessor((row) => row.eta.accurateRate, {
    id: 'eta',
    header: tr('ETA acertada', 'ETA accuracy'),
    cell: (info) => percent(info.getValue()),
    meta: { align: 'end' },
  }),
])

/**
 * The period's results by delivery zone, with the stops outside every zone last. Zones are drawn in Flota; without
 * any the section says where to draw them.
 */
export function ZoneResults({ period }: { period: Period }) {
  const zones = useQuery({
    queryKey: ['analytics', 'zones', period.from, period.to],
    queryFn: () => analytics.zones(period.from, period.to),
  })
  return (
    <section className="results-section">
      <div className="results-section-head">
        <h2>
          <MapIcon /> {tr('Por zona', 'By zone')}
        </h2>
        <p className="muted">
          {tr(
            'Cada parada cuenta en la zona de reparto donde cae, con las zonas como están dibujadas hoy.',
            'Each stop counts in the delivery zone it falls in, with the zones as they are drawn today.',
          )}{' '}
          <Link to="/flota?vista=reparto">{tr('Editar zonas', 'Edit zones')}</Link>
        </p>
      </div>
      {zones.error ? (
        <ErrorMessage error={zones.error} />
      ) : (
        <DataTable
          columns={COLUMNS}
          data={zones.data ?? []}
          rowKey={(row) => row.zoneId ?? 'outside'}
          loading={zones.isPending}
          emptyIcon={MapIcon}
          emptyTitle={tr('Sin zonas de reparto', 'No delivery zones')}
          empty={tr('Dibuja tus zonas en Flota › Zonas de reparto para ver los resultados de cada una.', 'Draw your zones in Fleet › Delivery zones to see the results of each one.')}
        />
      )}
    </section>
  )
}
