import type { CourierCode, ShipmentStatus } from './shipment'

/** Mirrors the COD DTOs (docs/API.md §8b, docs/modules/COD.md). Money in POISHA. */

export type SettlementStatus = 'PENDING' | 'PARTIAL' | 'SETTLED' | 'DISPUTED' | 'VOID'
export type PaymentMethod = 'BANK' | 'BKASH' | 'NAGAD' | 'CASH' | 'OTHER'
/** What the current user may do now (status and COD_MANAGE). */
export type SettlementAction = 'RECORD_PAYMENT' | 'DISPUTE' | 'RESOLVE' | 'VOID'
export type CodOutcome = Extract<ShipmentStatus, 'DELIVERED' | 'RETURNED'>

/** A finished courier shipment as COD sees it. */
export interface CodShipment {
  shipmentId: string
  orderId: string
  orderNumber: string
  trackingCode: string | null
  provider: CourierCode
  outcome: CodOutcome
  codAmount: number
  collectedAmount: number | null
  codMismatch: boolean
  courierCharge: number | null
  codFee: number | null
  returnFee: number | null
  /** Signed: delivered = collected − charge − COD fee; returned = −return fee. null = fees missing. */
  expectedPayout: number | null
  finishedAt: string | null
  settlementId: string | null
}

export interface CodShipmentListParams {
  provider?: CourierCode
  outcome?: CodOutcome
  page: number
  size: number
}

export interface SettlementItem {
  shipmentId: string
  orderId: string
  orderNumber: string
  trackingCode: string | null
  outcome: CodOutcome
  codAmount: number
  collectedAmount: number | null
  courierCharge: number | null
  codFee: number | null
  returnFee: number | null
  expectedPayout: number
  finishedAt: string | null
}

export interface SettlementPayment {
  amount: number
  receivedAt: string
  method: PaymentMethod
  reference: string | null
  recordedBy: { id: string; name: string }
  recordedAt: string
}

export interface Settlement {
  id: string
  /** "STL-12". */
  number: string
  provider: CourierCode
  periodFrom: string | null
  periodTo: string | null
  providerReference: string | null
  items: SettlementItem[]
  expectedAmount: number
  receivedAmount: number
  /** received − expected: negative = the courier paid less. Always computed by the server. */
  difference: number
  status: SettlementStatus
  disputeReason: string | null
  voidReason: string | null
  notes: string | null
  payments: SettlementPayment[]
  allowedActions: SettlementAction[]
  createdBy: { id: string; name: string }
  receivedAt: string | null
  version: number
  createdAt: string
  updatedAt: string
}

export interface SettlementSummary {
  id: string
  number: string
  provider: CourierCode
  periodFrom: string | null
  periodTo: string | null
  itemCount: number
  expectedAmount: number
  receivedAmount: number
  difference: number
  status: SettlementStatus
  createdAt: string
}

export interface SettlementListParams {
  status?: SettlementStatus
  provider?: CourierCode
  page: number
  size: number
}

/** Per courier: what it still owes. */
export interface Outstanding {
  provider: CourierCode
  unsettledCount: number
  unsettledExpected: number
  openSettlementCount: number
  openSettlementShortfall: number
  outstanding: number
}

export interface CreateSettlementRequest {
  requestId: string
  provider: CourierCode
  shipmentIds: string[]
  providerReference?: string
  notes?: string
}

export interface RecordPaymentRequest {
  requestId: string
  amount: number
  /** ISO instant. */
  receivedAt: string
  method: PaymentMethod
  reference?: string
}
