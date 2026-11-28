/** Mirrors the Returns DTOs (docs/API.md §8a, docs/modules/RETURNS.md). Money in POISHA. */

export type ReturnStatus = 'EXPECTED' | 'RECEIVED' | 'CLOSED'
export type ReturnReason = 'CUSTOMER_REFUSED' | 'UNREACHABLE' | 'WRONG_ITEM' | 'DAMAGED' | 'OTHER'
/** RTO = the order never reached the customer; AFTER_DELIVERY = the customer sends items back. */
export type ReturnKind = 'RTO' | 'AFTER_DELIVERY'
export type ReturnSource = 'COURIER' | 'MANUAL'
/** What the current user may do now (status and permissions). */
export type ReturnAction = 'RECEIVE' | 'CLOSE' | 'EDIT'

export interface ReturnItem {
  productId: string
  variantId: string
  sku: string
  productName: string
  variantName: string
  unitPrice: number
  expectedQuantity: number
  /** The three condition counts are null until the return is received. */
  restockableQuantity: number | null
  damagedQuantity: number | null
  missingQuantity: number | null
}

export interface ReturnActor {
  id: string
  name: string
}

export interface Return {
  id: string
  orderId: string
  orderNumber: string
  customer: { id: string; name: string; phone: string }
  shipmentId: string | null
  kind: ReturnKind
  source: ReturnSource
  status: ReturnStatus
  reason: ReturnReason
  items: ReturnItem[]
  returnShippingLoss: number | null
  /** Σ damaged units × unit price. */
  damagedValue: number
  notes: string | null
  allowedActions: ReturnAction[]
  createdBy: ReturnActor
  receivedBy: ReturnActor | null
  receivedAt: string | null
  closedBy: ReturnActor | null
  closedAt: string | null
  version: number
  createdAt: string
  updatedAt: string
}

export interface ReturnSummary {
  id: string
  orderId: string
  orderNumber: string
  customerName: string
  customerPhone: string
  kind: ReturnKind
  source: ReturnSource
  status: ReturnStatus
  reason: ReturnReason
  /** Σ expected units. */
  units: number
  returnShippingLoss: number | null
  createdAt: string
  receivedAt: string | null
}

export interface ReturnListParams {
  status?: ReturnStatus
  reason?: ReturnReason
  q?: string
  page: number
  size: number
}

export interface CreateReturnRequest {
  requestId: string
  reason: ReturnReason
  items: Array<{ variantId: string; quantity: number }>
  notes?: string
  returnShippingLoss?: number
}

export interface ReceiveReturnRequest {
  /** Every item of the return exactly once. missing = expected − restockable − damaged. */
  items: Array<{ variantId: string; restockable: number; damaged: number }>
  notes?: string
  returnShippingLoss?: number
}

export interface CloseReturnRequest {
  returnShippingLoss?: number
  notes?: string
}
