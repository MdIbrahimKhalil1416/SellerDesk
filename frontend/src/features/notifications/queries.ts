import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { notificationsApi } from '../../api/notifications'
import { useRealtimePollInterval } from '../../lib/realtime'
import type { NotificationListParams } from '../../types/notification'

/** Cache keys. Everything under ['notifications'] belongs to this feature. */
export const notificationKeys = {
  all: ['notifications'] as const,
  unreadCount: () => [...notificationKeys.all, 'unread-count'] as const,
  lists: () => [...notificationKeys.all, 'list'] as const,
  list: (params: NotificationListParams) => [...notificationKeys.lists(), params] as const,
}

/**
 * How often the badge asks for news. Live updates (docs/modules/REALTIME.md) refresh it at once;
 * this poll stays as a safety net (one small indexed count per minute, only while the tab is
 * visible), and drops to 30 s while live updates are down.
 */
export const UNREAD_POLL_MS = 60_000

export function useUnreadCount(enabled: boolean) {
  const refetchInterval = useRealtimePollInterval(UNREAD_POLL_MS)
  return useQuery({
    queryKey: notificationKeys.unreadCount(),
    queryFn: () => notificationsApi.unreadCount(),
    enabled,
    refetchInterval,
    refetchIntervalInBackground: false,
    // A failed poll is not worth a retry storm; the next interval tries again.
    retry: false,
  })
}

export function useNotificationList(params: NotificationListParams, options?: { enabled?: boolean }) {
  return useQuery({
    queryKey: notificationKeys.list(params),
    queryFn: () => notificationsApi.list(params),
    placeholderData: keepPreviousData,
    enabled: options?.enabled ?? true,
  })
}

function useInvalidateNotifications() {
  const queryClient = useQueryClient()
  return () => void queryClient.invalidateQueries({ queryKey: notificationKeys.all })
}

export function useMarkRead() {
  const invalidate = useInvalidateNotifications()
  return useMutation({ mutationFn: (id: string) => notificationsApi.markRead(id), onSuccess: invalidate })
}

export function useMarkAllRead() {
  const invalidate = useInvalidateNotifications()
  return useMutation({ mutationFn: () => notificationsApi.markAllRead(), onSuccess: invalidate })
}
