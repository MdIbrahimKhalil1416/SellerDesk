import type { Address } from './shop'
import type { LimitType, PaymentInfo, Plan, PlanRequestStatus, SubscriptionResponse } from './subscription'

export type ShopStatus = 'ACTIVE' | 'SUSPENDED'

export interface PlatformShopRow {
  id: string
  name: string
  ownerEmail: string | null
  phone: string
  status: ShopStatus
  plan: Plan
  createdAt: string
  ordersThisMonth: number
}

export interface PlatformShopOwner {
  id: string
  name: string
  email: string
  lastLoginAt: string | null
}

export interface PlatformShopDetail {
  id: string
  name: string
  phone: string
  email: string | null
  address: Address | null
  facebookPageUrl: string | null
  status: ShopStatus
  createdAt: string
  owner: PlatformShopOwner | null
  staffCount: number
  plan: Plan
  subscription: SubscriptionResponse
  usage: Record<LimitType, number>
  productCount: number
  orderCount: number
  lastOrderAt: string | null
  suspendedAt: string | null
  suspendReason: string | null
}

export interface PlatformPlanRequestRow {
  id: string
  shopId: string
  shopName: string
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

export interface PlatformStats {
  shops: {
    total: number
    active: number
    suspended: number
  }
  plans: Record<Plan, number>
  ordersThisMonth: number
  ordersToday: number
  newShopsLast30Days: number
  pendingPlanRequests: number
  computedAt: string
}

export interface PlatformAuditLog {
  id: string
  shopId: string | null
  scope: 'SHOP' | 'PLATFORM'
  action: string
  targetType: string
  targetId: string | null
  actorId: string
  actorName: string
  actorRole: string | null
  summary: string | null
  details: Record<string, string>
  ip: string | null
  createdAt: string
}
