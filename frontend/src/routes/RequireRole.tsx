import { Link, Outlet } from 'react-router'
import { ShieldIcon } from '../components/icons'
import { EmptyState } from '../components/ui/EmptyState'
import { useAuth } from '../features/auth/authContext'
import type { Role } from '../types/auth'

/**
 * Route guard by exact user role (e.g. SHOP_OWNER for audit logs, PLATFORM_ADMIN for platform).
 * Must be rendered inside ProtectedRoute.
 */
export function RequireRole({ role }: { role: Role }) {
  const { user } = useAuth()
  if (user?.role === role) return <Outlet />

  return (
    <EmptyState
      className="mx-auto max-w-md"
      icon={<ShieldIcon />}
      title="No access"
      text="You do not have permission to open this page."
      action={
        <Link to="/dashboard" className="inline-flex h-9 items-center rounded-md px-3.5 text-sm font-medium text-primary hover:bg-primary-soft">
          Back to dashboard
        </Link>
      }
    />
  )
}
