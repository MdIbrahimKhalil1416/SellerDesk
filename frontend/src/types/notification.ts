/** Mirrors the notification DTOs (docs/API.md §9a, docs/modules/NOTIFICATIONS.md). */

export type NotificationType = 'LOW_STOCK' | 'STALE_PENDING_ORDER' | 'RETURN_RECEIVED' | 'SETTLEMENT_DIFFERENCE' | 'DAILY_SUMMARY'
export type NotificationSeverity = 'INFO' | 'WARNING'
export type NotificationLinkKind = 'ORDER' | 'RETURN' | 'SETTLEMENT' | 'VARIANT' | 'INVENTORY' | 'DASHBOARD'

export interface NotificationLink {
  kind: NotificationLinkKind
  /** null for INVENTORY / DASHBOARD. */
  id: string | null
}

export interface AppNotification {
  id: string
  type: NotificationType
  severity: NotificationSeverity
  title: string
  message: string
  link: NotificationLink | null
  /** Read by the current user (read state is per user). */
  read: boolean
  createdAt: string
}

export interface NotificationListParams {
  unread?: boolean
  page: number
  size: number
}
