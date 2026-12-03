import { useEffect, useState, type ReactNode } from 'react'
import { NavLink, Outlet, useLocation } from 'react-router'
import {
  ChevronDownIcon,
  CloseIcon,
  HistoryIcon,
  HomeIcon,
  LogoutIcon,
  MenuIcon,
  MoonIcon,
  OrdersIcon,
  PlanIcon,
  ShieldIcon,
  SunIcon,
} from '../components/icons'
import { Avatar } from '../components/ui/Avatar'
import { Dropdown } from '../components/ui/Dropdown'
import { ToastProvider } from '../components/ui/Toast'
import { useAuth } from '../features/auth/authContext'
import { cn } from '../lib/cn'
import { useTheme } from '../lib/theme'
import { Breadcrumbs } from './Breadcrumbs'

interface PlatformNavItem {
  label: string
  to: string
  icon: ReactNode
  end?: boolean
}

const PLATFORM_NAV: PlatformNavItem[] = [
  { label: 'Overview', to: '/platform', icon: <HomeIcon size={18} />, end: true },
  { label: 'Shops', to: '/platform/shops', icon: <OrdersIcon size={18} /> },
  { label: 'Upgrade requests', to: '/platform/plan-requests', icon: <PlanIcon size={18} /> },
  { label: 'Audit log', to: '/platform/audit-logs', icon: <HistoryIcon size={18} /> },
]

/**
 * Dedicated shell for PLATFORM_ADMIN users (docs/modules/PLATFORM.md §11): no shop sidebar,
 * no shop context, only platform-operator navigation.
 */
export function PlatformLayout() {
  const [drawerOpen, setDrawerOpen] = useState(false)
  const { pathname } = useLocation()
  const [lastPathname, setLastPathname] = useState(pathname)
  if (pathname !== lastPathname) {
    setLastPathname(pathname)
    setDrawerOpen(false)
  }

  useEffect(() => {
    if (!drawerOpen) return
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && setDrawerOpen(false)
    document.addEventListener('keydown', onKey)
    document.body.style.overflow = 'hidden'
    return () => {
      document.removeEventListener('keydown', onKey)
      document.body.style.overflow = ''
    }
  }, [drawerOpen])

  return (
    <ToastProvider>
      <div className="min-h-screen bg-canvas text-fg">
        <a
          href="#main"
          className="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-[70] focus:rounded-md focus:bg-surface focus:px-3 focus:py-2 focus:text-sm focus:shadow-overlay"
        >
          Skip to content
        </a>

        <aside className="fixed inset-y-0 left-0 z-30 hidden w-60 border-r border-sidebar-border bg-sidebar lg:block">
          <PlatformSidebar />
        </aside>

        {drawerOpen && (
          <div className="fixed inset-0 z-40 lg:hidden">
            <div className="absolute inset-0 animate-fade-in bg-backdrop" onClick={() => setDrawerOpen(false)} />
            <aside
              className="absolute inset-y-0 left-0 w-72 max-w-[85%] animate-slide-in-left bg-sidebar shadow-overlay"
              role="dialog"
              aria-modal="true"
              aria-label="Platform navigation"
            >
              <button
                type="button"
                onClick={() => setDrawerOpen(false)}
                className="absolute right-2 top-3 rounded-md p-2 text-sidebar-fg-muted transition-colors duration-150 ease-out hover:bg-sidebar-hover hover:text-sidebar-fg-strong"
                aria-label="Close menu"
              >
                <CloseIcon size={18} />
              </button>
              <PlatformSidebar onNavigate={() => setDrawerOpen(false)} />
            </aside>
          </div>
        )}

        <div className="lg:pl-60">
          <PlatformTopBar onOpenMenu={() => setDrawerOpen(true)} />
          <main id="main" tabIndex={-1} className="mx-auto max-w-7xl px-4 py-6 outline-none sm:px-6 lg:px-8">
            <Outlet />
          </main>
        </div>
      </div>
    </ToastProvider>
  )
}

function PlatformSidebar({ onNavigate }: { onNavigate?: () => void }) {
  return (
    <div className="flex h-full flex-col select-none">
      <div className="flex h-14 items-center gap-2.5 border-b border-sidebar-border px-4">
        <div className="grid h-8 w-8 shrink-0 place-items-center rounded-md bg-primary text-primary-fg">
          <ShieldIcon size={16} />
        </div>
        <div className="min-w-0">
          <p className="truncate text-[15px] font-semibold tracking-tight text-sidebar-fg-strong">SellerDesk</p>
          <p className="truncate text-[11px] font-medium text-sidebar-fg-muted">Platform Admin</p>
        </div>
      </div>

      <nav className="flex-1 overflow-y-auto px-2.5 py-4" aria-label="Platform">
        <div className="mb-1 px-3 text-[11px] font-semibold uppercase tracking-wider text-sidebar-fg-muted">
          Operator
        </div>
        <ul className="space-y-0.5">
          {PLATFORM_NAV.map((item) => (
            <li key={item.to}>
              <NavLink
                to={item.to}
                end={item.end}
                onClick={onNavigate}
                className={({ isActive }) =>
                  cn(
                    'relative flex h-9 items-center gap-3 rounded-md px-3 text-[13px] font-medium transition-colors duration-150 ease-out',
                    isActive
                      ? 'bg-sidebar-active text-sidebar-fg-strong'
                      : 'text-sidebar-fg hover:bg-sidebar-hover hover:text-sidebar-fg-strong',
                  )
                }
              >
                {({ isActive }) => (
                  <>
                    {isActive && <span aria-hidden="true" className="absolute inset-y-1.5 left-0 w-[3px] rounded-r bg-primary" />}
                    {item.icon}
                    <span className="truncate">{item.label}</span>
                  </>
                )}
              </NavLink>
            </li>
          ))}
        </ul>
      </nav>
    </div>
  )
}

function PlatformTopBar({ onOpenMenu }: { onOpenMenu: () => void }) {
  const { user, logout } = useAuth()
  const { theme, toggle } = useTheme()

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
        <button
          type="button"
          onClick={toggle}
          className="rounded-md p-2 text-fg-muted transition-colors duration-150 ease-out hover:bg-surface-sunken hover:text-fg"
          aria-label={theme === 'dark' ? 'Switch to light theme' : 'Switch to dark theme'}
        >
          {theme === 'dark' ? <SunIcon size={17} /> : <MoonIcon size={17} />}
        </button>

        {user && (
          <Dropdown
            align="end"
            triggerLabel={`Account menu for ${user.name}`}
            trigger={
              <span className="flex items-center gap-2 rounded-md py-1 pl-1.5 pr-2 text-left transition-colors duration-150 ease-out hover:bg-surface-sunken">
                <Avatar name={user.name} size="sm" />
                <span className="hidden max-w-[140px] truncate text-[13px] font-medium text-fg sm:block">
                  {user.name}
                </span>
                <ChevronDownIcon size={14} className="text-fg-subtle" />
              </span>
            }
            header={
              <div className="min-w-0">
                <p className="truncate text-sm font-medium text-fg">{user.name}</p>
                <p className="truncate text-xs text-fg-muted">{user.email}</p>
                <p className="mt-1 truncate text-xs text-fg-subtle">Platform Admin</p>
              </div>
            }
            items={[
              {
                label: 'Log out',
                icon: <LogoutIcon />,
                danger: true,
                onSelect: () => void logout(),
              },
            ]}
          />
        )}
      </div>
    </header>
  )
}
