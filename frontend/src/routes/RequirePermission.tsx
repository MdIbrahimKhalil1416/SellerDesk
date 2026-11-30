import { Link, Outlet } from 'react-router'
import { usePermissions } from '../features/auth/usePermissions'
import type { Permission } from '../types/auth'
import { ShieldIcon } from '../components/icons'
import { EmptyState } from '../components/ui/EmptyState'

/**
 * Route guard: child routes render only with `permission` (or any one of `anyOf`), otherwise a
 * friendly "no access" page. Must be inside ProtectedRoute (it assumes a logged-in user).
 */
export function RequirePermission({ permission, anyOf }: { permission?: Permission; anyOf?: Permission[] }) {
  const { can } = usePermissions()
  const needed = anyOf ?? (permission ? [permission] : [])
  if (needed.some((p) => can(p))) return <Outlet />

  return (
    <EmptyState
      className="mx-auto max-w-md"
      icon={<ShieldIcon />}
      title="No access"
      text="You do not have permission to open this page. Ask the shop owner if you need it."
      action={
        <Link to="/dashboard" className="inline-flex h-9 items-center rounded-md px-3.5 text-sm font-medium text-primary hover:bg-primary-soft">
          Back to dashboard
        </Link>
      }
    />
  )
}
