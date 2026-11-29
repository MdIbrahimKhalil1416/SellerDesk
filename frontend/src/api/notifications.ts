import type { Page } from '../types/api'
import type { AppNotification, NotificationListParams } from '../types/notification'
import { api } from './client'

const BASE = '/api/v1/notifications'

/** Thin wrappers around the notification endpoints (docs/API.md §9a). The shop comes from the token. */
export const notificationsApi = {
  async list({ unread, page, size }: NotificationListParams): Promise<Page<AppNotification>> {
    const { data } = await api.get<Page<AppNotification>>(BASE, { params: { unread: unread ? true : undefined, page, size } })
    return data
  },

  /** Capped at 99 by the server. */
  async unreadCount(): Promise<number> {
    const { data } = await api.get<{ count: number }>(`${BASE}/unread-count`)
    return data.count
  },

  /** For the current user only; idempotent. */
  async markRead(id: string): Promise<AppNotification> {
    const { data } = await api.post<AppNotification>(`${BASE}/${encodeURIComponent(id)}/read`)
    return data
  },

  async markAllRead(): Promise<number> {
    const { data } = await api.post<{ updated: number }>(`${BASE}/read-all`)
    return data.updated
  },
}
