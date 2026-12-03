export type Plan = 'FREE' | 'STARTER' | 'PRO'

export type LimitType = 'ORDERS_PER_MONTH' | 'ACTIVE_PRODUCTS' | 'STAFF_USERS'

export type SubscriptionStatus = 'ACTIVE' | 'EXPIRED'

export type PlanRequestStatus =
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'REJECTED'
  | 'PAYMENT_FAILED'
  | 'CANCELLED'

export type PaymentStatus = 'PAID' | 'FAILED' | 'REFUNDED'

export interface PaymentInfo {
  provider: string
  reference: string | null
  status: PaymentStatus
  paidAt: string | null
  failureReason: string | null
  refundReference: string | null
  refundedAt: string | null
}

export interface PlanRequest {
  id: string
  shopId: string
  requestId: string
  fromPlan: Plan
  toPlan: Plan
  amount: number
  payment: PaymentInfo | null
  status: PlanRequestStatus
  decidedByName: string | null
  decidedAt: string | null
  decisionNote: string | null
  createdByName: string | null
  createdAt: string
}

export interface SubscriptionResponse {
  plan: Plan
  status: SubscriptionStatus
  currentPeriodStart: string | null
  currentPeriodEnd: string | null
  limits: Record<LimitType, number>
  usage: Record<LimitType, number>
  pendingRequest: PlanRequest | null
}

export interface PlanOption {
  plan: Plan
  price: number
  limits: Record<LimitType, number>
}

export interface UpgradeRequestBody {
  requestId: string
  toPlan: Plan
}
