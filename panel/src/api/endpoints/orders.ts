import { api } from '../http'
import { importForm } from './forms'
import type {
  ImportReport,
  OrderStatus,
  OrderStop,
  OrderView,
  PageResult,
  VehicleSkill,
} from '../types'

export interface OrderRequest {
  externalRef: string
  customerCode?: string
  customerId?: string
  locationId?: string | null
  serviceDate: string
  kind: string
  priority: string
  demand: number[]
  pickup?: number[]
  windowOpens?: string | null
  windowCloses?: string | null
  requiredSkills?: VehicleSkill[]
  amountDueCents?: number | null
  notes?: string | null
  version?: number
}

export const orders = {
  search: (filters: {
    date?: string
    status?: OrderStatus | ''
    customerId?: string
    /** Part of the reference, or words of the customer's name or code */
    q?: string
    page: number
    size?: number
  }) =>
    api<PageResult<OrderView>>('/api/v1/orders', {
      query: {
        date: filters.date,
        status: filters.status,
        customerId: filters.customerId,
        q: filters.q || undefined,
        page: filters.page,
        size: filters.size ?? 100,
      },
    }),
  // Answers nothing (204) while no plan has placed the order on a route
  // 204 while no plan placed it; null rather than undefined, which the query cache refuses as data
  stop: (id: string) => api<OrderStop | undefined>(`/api/v1/orders/${id}/stop`).then((placed) => placed ?? null),
  create: (body: OrderRequest) => api<OrderView>('/api/v1/orders', { json: body }),
  cancel: (id: string, reason: string) => api<OrderView>(`/api/v1/orders/${id}/cancel`, { json: { reason } }),
  reschedule: (id: string, serviceDate: string, reason: string) =>
    api<OrderView>(`/api/v1/orders/${id}/reschedule`, {
      json: { serviceDate, reason },
    }),
  import: (file: File, serviceDate: string, dryRun: boolean, skipInvalid = false) =>
    api<ImportReport>('/api/v1/orders/import', {
      query: { serviceDate, dryRun, skipInvalid },
      form: importForm(file),
    }),
}
