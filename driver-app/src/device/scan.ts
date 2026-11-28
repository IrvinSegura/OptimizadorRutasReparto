import type { OrderLine } from '../api/types'

// The code on a package is the order's reference, often with the distributor's prefix or check digits around it

function normalized(code: string): string {
  return code.toUpperCase().replace(/[^0-9A-Z]/g, '')
}

// A short reference would match inside unrelated codes
const MIN_PARTIAL = 4

/**
 * The stop's order a scanned or typed code belongs to: the same reference, or one the code contains.
 */
export function orderOfCode(code: string, orders: OrderLine[]): OrderLine | null {
  const read = normalized(code)
  if (!read) {
    return null
  }
  const withRef = orders.filter((order) => order.orderRef && normalized(order.orderRef))
  return (
    withRef.find((order) => normalized(order.orderRef!) === read) ??
    withRef.find((order) => {
      const ref = normalized(order.orderRef!)
      return ref.length >= MIN_PARTIAL && read.includes(ref)
    }) ??
    null
  )
}
