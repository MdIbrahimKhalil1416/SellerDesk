import type { NotificationLink } from '../../types/notification'

/**
 * Where a notification leads. The backend sends `{kind, id}`, never a URL, so the routes stay
 * the frontend's business. null = nothing to open.
 */
export function pathOf(link: NotificationLink | null): string | null {
  if (!link) return null
  const id = link.id ? encodeURIComponent(link.id) : null
  switch (link.kind) {
    case 'ORDER':
      return id ? `/orders/${id}` : '/orders'
    case 'RETURN':
      return id ? `/returns/${id}` : '/returns'
    case 'SETTLEMENT':
      return id ? `/cod/settlements/${id}` : '/cod/settlements'
    case 'VARIANT':
      return id ? `/inventory/variants/${id}` : '/inventory'
    case 'INVENTORY':
      return '/inventory'
    case 'DASHBOARD':
      return '/dashboard'
  }
}
