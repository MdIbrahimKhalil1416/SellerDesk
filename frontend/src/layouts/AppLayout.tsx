import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useState, type ReactNode } from 'react'
import { Link, Navigate, NavLink, Outlet, useLocation } from 'react-router'
import {
  BoxIcon,
  CashIcon,
  ChartIcon,
  CloseIcon,
  CollapseIcon,
  ExpandIcon,
  HomeIcon,
  LayersIcon,
  LogoutIcon,
  MenuIcon,
  MoonIcon,
  OrdersIcon,
  PlanIcon,
  ProfitIcon,
  ReceiptIcon,
  ReturnIcon,
  SettingsIcon,
  ShieldIcon,
  SunIcon,
  TruckIcon,
  UsersIcon,
  ChevronDownIcon,
  HistoryIcon,
} from '../components/icons'
import { Alert } from '../components/ui/Alert'
import { Avatar } from '../components/ui/Avatar'
import { Dropdown } from '../components/ui/Dropdown'
import { LiveIndicator } from '../components/ui/LiveIndicator'
import { ToastProvider } from '../components/ui/Toast'
import { useAuth } from '../features/auth/authContext'
import { usePermissions } from '../features/auth/usePermissions'
import { NotificationBell } from '../features/notifications/components/NotificationBell'
import { useShop } from '../features/settings/queries'
import { overLimitDescriptions } from '../features/subscription/subscriptionHelpers'
import { useSubscription } from '../features/subscription/queries'
import { subscribePlanLimitReached } from '../lib/apiError'
import { cn } from '../lib/cn'
import { useRealtime, type RealtimeStatus } from '../lib/realtime'
import { thumbnailUrl } from '../lib/imageUrl'
import { useTheme } from '../lib/theme'
import type { ApiError } from '../types/api'
import type { Permission, Role } from '../types/auth'
import { Breadcrumbs } from './Breadcrumbs'

interface NavItem {
  label: string
  to: string
  icon: ReactNode
  /** Shown only to users with this permission. */
  permission?: Permission
  /** Shown to users with any one of these permissions. */
  anyOf?: Permission[]
  /** Shown only to users with this exact role (e.g. SHOP_OWNER). */
  role?: Role
}

/** Groups of the sidebar (docs/UI.md §5). A group without any visible item is not shown. */
const NAV: Array<{ label: string; items: NavItem[] }> = [
  {
    label: 'Overview',
    items: [
      { label: 'Dashboard', to: '/dashboard', icon: <HomeIcon size={18} /> },
      { label: 'Analytics', to: '/analytics', icon: <ChartIcon size={18} />, permission: 'ANALYTICS_VIEW' },
      { label: 'Profit', to: '/profit', icon: <ProfitIcon size={18} />, permission: 'PROFIT_VIEW' },
    ],
  },
  {
    label: 'Sales',
    items: [
      { label: 'Orders', to: '/orders', icon: <OrdersIcon size={18} />, permission: 'ORDER_VIEW' },
      { label: 'Shipments', to: '/shipments', icon: <TruckIcon size={18} />, permission: 'ORDER_VIEW' },
      { label: 'Returns', to: '/returns', icon: <ReturnIcon size={18} />, permission: 'RETURN_VIEW' },
      { label: 'Customers', to: '/customers', icon: <UsersIcon size={18} />, permission: 'CUSTOMER_VIEW' },
    ],
  },
  {
    label: 'Catalog',
    items: [
      { label: 'Products', to: '/products', icon: <BoxIcon size={18} />, permission: 'PRODUCT_VIEW' },
      { label: 'Inventory', to: '/inventory', icon: <LayersIcon size={18} />, permission: 'STOCK_VIEW' },
    ],
  },
  {
    label: 'Finance',
    items: [
      { label: 'COD', to: '/cod', icon: <CashIcon size={18} />, permission: 'COD_VIEW' },
      { label: 'Expenses', to: '/expenses', icon: <ReceiptIcon size={18} />, anyOf: ['PROFIT_VIEW', 'EXPENSE_MANAGE'] },
    ],
  },
  {
    label: 'Shop',
    items: [
      { label: 'Staff', to: '/staff', icon: <ShieldIcon size={18} />, permission: 'STAFF_MANAGE' },
      { label: 'Settings', to: '/settings', icon: <SettingsIcon size={18} />, permission: 'SHOP_SETTINGS' },
      { label: 'Plan & usage', to: '/subscription', icon: <PlanIcon size={18} /> },
      { label: 'Audit log', to: '/audit-logs', icon: <HistoryIcon size={18} />, role: 'SHOP_OWNER' },
    ],
  },
]

const COLLAPSED_KEY = 'sellerdesk.sidebarCollapsed'

function readCollapsed(): boolean {
  try {
    return localStorage.getItem(COLLAPSED_KEY) === '1'
  } catch {
    return false
  }
}

/**
 * The logged-in frame (docs/UI.md §5). Large screens: a fixed navy sidebar (collapsible to icons,
 * remembered per browser). Small screens: the sidebar is a drawer opened with the menu button and
 * closed by the backdrop, Escape, or clicking a link.
 */
export function AppLayout() {
  const { user } = useAuth()
  const queryClient = useQueryClient()
  // One live-updates socket per tab for shop users (docs/modules/REALTIME.md §6).
  const realtime = useRealtime(queryClient, Boolean(user && user.role !== 'PLATFORM_ADMIN'))
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [collapsed, setCollapsed] = useState(readCollapsed)
  const { pathname } = useLocation()

  // Close the drawer on every page change, also when a page navigates by itself
  // (e.g. "Leave" in an unsaved-changes dialog after a sidebar click). Done during render with
  // the "previous value" pattern instead of an effect, so there is no extra render.
  const [lastPathname, setLastPathname] = useState(pathname)
  if (pathname !== lastPathname) {
    setLastPathname(pathname)
    setDrawerOpen(false)
  }

  useEffect(() => {
    if (!drawerOpen) return
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && setDrawerOpen(false)
    document.addEventListener('keydown', onKey)
    document.body.style.overflow = 'hidden' // no background scrolling behind the drawer
    return () => {
      document.removeEventListener('keydown', onKey)
      document.body.style.overflow = ''
    }
  }, [drawerOpen])

  if (user?.role === 'PLATFORM_ADMIN') {
    return <Navigate to="/platform" replace />
  }

  function toggleCollapsed() {
    setCollapsed((c) => {
      try {
        localStorage.setItem(COLLAPSED_KEY, c ? '0' : '1')
      } catch {
        // Storage blocked: the choice lasts for this visit.
      }
      return !c
    })
  }

  return (
    <ToastProvider>
      <div className="min-h-screen bg-canvas text-fg">
        <a
          href="#main"
          className="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-[70] focus:rounded-md focus:bg-surface focus:px-3 focus:py-2 focus:text-sm focus:shadow-overlay"
        >
          Skip to content
        </a>

        {/* Desktop sidebar */}
        <aside
          className={cn(
            'fixed inset-y-0 left-0 z-30 hidden border-r border-sidebar-border bg-sidebar transition-[width] duration-200 ease-out lg:block',
            collapsed ? 'w-16' : 'w-60',
          )}
        >
          <Sidebar collapsed={collapsed} onToggleCollapsed={toggleCollapsed} />
        </aside>

        {/* Mobile drawer */}
        {drawerOpen && (
          <div className="fixed inset-0 z-40 lg:hidden">
            <div className="absolute inset-0 animate-fade-in bg-backdrop" onClick={() => setDrawerOpen(false)} />
            <aside className="absolute inset-y-0 left-0 w-72 max-w-[85%] animate-slide-in-left bg-sidebar shadow-overlay" role="dialog" aria-modal="true" aria-label="Navigation">
              <button
                type="button"
                onClick={() => setDrawerOpen(false)}
                className="absolute right-2 top-3 rounded-md p-2 text-sidebar-fg-muted transition-colors duration-150 ease-out hover:bg-sidebar-hover hover:text-sidebar-fg-strong"
                aria-label="Close menu"
              >
                <CloseIcon size={18} />
              </button>
              <Sidebar collapsed={false} onNavigate={() => setDrawerOpen(false)} />
            </aside>
          </div>
        )}

        <div className={cn('transition-[padding] duration-200 ease-out', collapsed ? 'lg:pl-16' : 'lg:pl-60')}>
          <TopBar onOpenMenu={() => setDrawerOpen(true)} liveStatus={realtime.status} />
          <main id="main" tabIndex={-1} className="mx-auto max-w-7xl px-4 py-6 outline-none sm:px-6 lg:px-8">
            <SubscriptionBanners />
            <Outlet />
          </main>
        </div>
      </div>
    </ToastProvider>
  )
}

function SubscriptionBanners() {
  const { user } = useAuth()
  const { pathname } = useLocation()
  const isShopUser = Boolean(user && user.role !== 'PLATFORM_ADMIN')
  const { data: subscription } = useSubscription(isShopUser)
  const [limitError, setLimitError] = useState<ApiError | null>(null)
  const [dismissedExpiry, setDismissedExpiry] = useState(false)

  useEffect(() => subscribePlanLimitReached((err) => setLimitError(err)), [])

  if (!isShopUser) return null

  const overLimits = subscription
    ? overLimitDescriptions(subscription.plan, subscription.limits, subscription.usage)
    : []
  const showDowngrade = overLimits.length > 0 && pathname !== '/subscription'
  const showExpired = subscription?.status === 'EXPIRED' && !dismissedExpiry && pathname !== '/subscription'

  if (!limitError && !showDowngrade && !showExpired) return null

  return (
    <div className="mb-4 space-y-2">
      {limitError && (
        <Alert tone="error" title="Plan limit reached">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>
              {limitError.message}{' '}
              <Link to="/subscription" className="font-medium text-primary underline">
                View plan &amp; upgrade
              </Link>
            </span>
            <button
              type="button"
              onClick={() => setLimitError(null)}
              className="rounded-md px-2 py-0.5 text-xs font-medium text-fg-muted hover:bg-surface-sunken hover:text-fg"
              aria-label="Dismiss limit notice"
            >
              Dismiss
            </button>
          </div>
        </Alert>
      )}
      {showExpired && (
        <Alert tone="warning" title="Your paid plan expired">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <span>
              Your shop is now on the {subscription.plan} plan. Existing data stays intact.{' '}
              <Link to="/subscription" className="font-medium text-primary underline">
                Review plan
              </Link>
            </span>
            <button
              type="button"
              onClick={() => setDismissedExpiry(true)}
              className="rounded-md px-2 py-0.5 text-xs font-medium text-fg-muted hover:bg-surface-sunken hover:text-fg"
              aria-label="Dismiss expiry notice"
            >
              Dismiss
            </button>
          </div>
        </Alert>
      )}
      {showDowngrade && (
        <Alert tone="warning" title="Plan usage over limit">
          <div className="space-y-1">
            {overLimits.map((msg) => (
              <p key={msg}>{msg}</p>
            ))}
            <p>
              <Link to="/subscription" className="font-medium text-primary underline">
                Manage plan &amp; limits
              </Link>
            </p>
          </div>
        </Alert>
      )}
    </div>
  )
}

/** @param onNavigate called when a link is clicked (closes the mobile drawer) */
function Sidebar({ collapsed, onNavigate, onToggleCollapsed }: { collapsed: boolean; onNavigate?: () => void; onToggleCollapsed?: () => void }) {
  const shopName = useShopName()
  const logoUrl = thumbnailUrl(useShop().data?.logoUrl ?? null, 64)
  const { user } = useAuth()
  const { can } = usePermissions()
  const groups = NAV.map((g) => ({
    ...g,
    items: g.items.filter((item) => {
      if (item.role && user?.role !== item.role) return false
      return item.anyOf ? item.anyOf.some((p) => can(p)) : !item.permission || can(item.permission)
    }),
  })).filter((g) => g.items.length > 0)

  return (
    <div className="flex h-full flex-col text-sidebar-fg">
      <div className={cn('flex h-14 shrink-0 items-center gap-2.5 border-b border-sidebar-border', collapsed ? 'justify-center px-2' : 'px-4')}>
        {logoUrl ? (
          <img src={logoUrl} alt="" className="h-8 w-8 shrink-0 rounded-md object-cover" />
        ) : (
          <span aria-hidden="true" className="flex h-8 w-8 shrink-0 items-center justify-center rounded-md bg-primary-solid text-sm font-semibold text-fg-on-solid">
            S
          </span>
        )}
        {!collapsed && (
          <div className="min-w-0">
            <div className="truncate text-sm font-semibold text-sidebar-fg-strong">{shopName ?? 'SellerDesk'}</div>
            <div className="text-[11px] font-medium uppercase tracking-wider text-sidebar-fg-muted">SellerDesk</div>
          </div>
        )}
      </div>

      <nav className="flex-1 overflow-y-auto px-2 py-3" aria-label="Main">
        {groups.map((group) => (
          <div key={group.label} className="mb-4 last:mb-0">
            {collapsed ? (
              <div className="mx-3 mb-2 border-t border-sidebar-border first:hidden" aria-hidden="true" />
            ) : (
              <div className="mb-1 px-3 text-[11px] font-semibold uppercase tracking-wider text-sidebar-fg-muted">{group.label}</div>
            )}
            <ul className="space-y-0.5">
              {group.items.map((item) => (
                <li key={item.to}>
                  <NavLink
                    to={item.to}
                    onClick={onNavigate}
                    title={collapsed ? item.label : undefined}
                    aria-label={collapsed ? item.label : undefined}
                    className={({ isActive }) =>
                      cn(
                        'relative flex h-9 items-center gap-3 rounded-md text-[13px] font-medium transition-colors duration-150 ease-out',
                        collapsed ? 'justify-center px-0' : 'px-3',
                        isActive ? 'bg-sidebar-active text-sidebar-fg-strong' : 'text-sidebar-fg hover:bg-sidebar-hover hover:text-sidebar-fg-strong',
                      )
                    }
                  >
                    {({ isActive }) => (
                      <>
                        {isActive && <span aria-hidden="true" className="absolute inset-y-1.5 left-0 w-[3px] rounded-r bg-primary" />}
                        {item.icon}
                        {!collapsed && <span className="truncate">{item.label}</span>}
                      </>
                    )}
                  </NavLink>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </nav>

      {onToggleCollapsed && (
        <div className="border-t border-sidebar-border p-2">
          <button
            type="button"
            onClick={onToggleCollapsed}
            aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
            aria-expanded={!collapsed}
            className={cn(
              'flex h-8 w-full items-center gap-2 rounded-md text-[13px] text-sidebar-fg-muted transition-colors duration-150 ease-out hover:bg-sidebar-hover hover:text-sidebar-fg-strong',
              collapsed ? 'justify-center' : 'px-3',
            )}
          >
            {collapsed ? <ExpandIcon /> : <CollapseIcon />}
            {!collapsed && 'Collapse'}
          </button>
        </div>
      )}
    </div>
  )
}

function liveState(status: RealtimeStatus) {
  if (status === 'online') return 'online' as const
  if (status === 'connecting' || status === 'idle') return 'connecting' as const
  return 'offline' as const
}

function TopBar({ onOpenMenu, liveStatus }: { onOpenMenu: () => void; liveStatus: RealtimeStatus }) {
  const { user, logout } = useAuth()
  const shopName = useShopName()
  const { theme, toggle } = useTheme()
  const role = user?.role.replace('_', ' ').toLowerCase()

  return (
    <header className="sticky top-0 z-20 flex h-14 items-center gap-3 border-b border-border bg-surface px-4 sm:px-6 lg:px-8">
      <button
        type="button"
        onClick={onOpenMenu}
        className="-ml-1.5 rounded-md p-2 text-fg-muted transition-colors duration-150 ease-out hover:bg-surface-sunken hover:text-fg lg:hidden"
        aria-label="Open menu"
      >
        <MenuIcon size={18} />
      </button>
      <div className="min-w-0 flex-1">
        <Breadcrumbs />
      </div>
      <div className="flex items-center gap-1">
        {user && user.role !== 'PLATFORM_ADMIN' && <LiveIndicator state={liveState(liveStatus)} />}
        <button
          type="button"
          onClick={toggle}
          className="rounded-md p-2 text-fg-muted transition-colors duration-150 ease-out hover:bg-surface-sunken hover:text-fg"
          aria-label={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
          title={theme === 'dark' ? 'Light theme' : 'Dark theme'}
        >
          {theme === 'dark' ? <SunIcon size={18} /> : <MoonIcon size={18} />}
        </button>
        {/* Notifications belong to a shop; the platform admin has none. */}
        {user && user.role !== 'PLATFORM_ADMIN' && <NotificationBell />}
        <div className="ml-1">
          <Dropdown
            triggerLabel={`Account menu for ${user?.name ?? 'you'}`}
            triggerClassName="py-1 pl-1 pr-1.5"
            trigger={
              <>
                <Avatar name={user?.name} size="sm" />
                <span className="hidden max-w-40 truncate text-[13px] font-medium text-fg sm:inline">{user?.name}</span>
                <span className="hidden text-fg-subtle sm:inline">
                  <ChevronDownIcon size={14} />
                </span>
              </>
            }
            header={
              <div className="min-w-0">
                <p className="truncate text-sm font-medium text-fg">{user?.name}</p>
                <p className="truncate text-xs text-fg-muted">{user?.email}</p>
                <p className="mt-1 truncate text-xs capitalize text-fg-subtle">
                  {role}
                  {shopName ? ` · ${shopName}` : ''}
                </p>
              </div>
            }
            items={[{ label: 'Log out', icon: <LogoutIcon />, onSelect: () => void logout() }]}
          />
        </div>
      </div>
    </header>
  )
}

/**
 * The shop name from GET /shop (updated right after saving settings), falling back to the one
 * from /auth/me while that loads. null for PLATFORM_ADMIN.
 */
function useShopName(): string | null {
  const { shop } = useAuth()
  const details = useShop()
  return details.data?.name ?? shop?.name ?? null
}
