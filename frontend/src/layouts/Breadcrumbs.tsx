import { useSyncExternalStore } from 'react'
import { Link, useLocation } from 'react-router'
import { ChevronRightIcon } from '../components/icons'
import { currentPageLabel, subscribe } from './breadcrumbStore'

/** Labels of the first path segment (the section). */
const SECTIONS: Record<string, string> = {
  dashboard: 'Dashboard',
  analytics: 'Analytics',
  profit: 'Profit',
  orders: 'Orders',
  shipments: 'Shipments',
  returns: 'Returns',
  customers: 'Customers',
  products: 'Products',
  inventory: 'Inventory',
  cod: 'COD',
  expenses: 'Expenses',
  staff: 'Staff',
  settings: 'Settings',
  subscription: 'Plan & usage',
  'audit-logs': 'Audit log',
  platform: 'Platform',
  notifications: 'Notifications',
  design: 'Design system',
}

const SUBSECTIONS: Record<string, string> = {
  new: 'New',
  settlements: 'Settlements',
  variants: 'Variant',
  shops: 'Shops',
  'plan-requests': 'Upgrade requests',
  'audit-logs': 'Audit log',
}

/** "Orders / SD-1042" from the URL. An id segment shows the page's label, else "Details". */
export function Breadcrumbs() {
  const { pathname } = useLocation()
  const label = useSyncExternalStore(subscribe, currentPageLabel)
  const segments = pathname.split('/').filter(Boolean)
  if (segments.length === 0) return null

  const crumbs: Array<{ to: string; label: string }> = []
  let path = ''
  segments.forEach((segment, i) => {
    path += `/${segment}`
    const isLast = i === segments.length - 1
    const known = i === 0 ? SECTIONS[segment] : SUBSECTIONS[segment]
    // "/inventory/variants/:id" has no page at "/inventory/variants": skip that crumb.
    if (segment === 'variants') return
    crumbs.push({ to: path, label: known ?? (isLast && label ? label : 'Details') })
  })

  return (
    <nav aria-label="Breadcrumb" className="min-w-0">
      <ol className="flex min-w-0 items-center gap-1.5 text-[13px]">
        {crumbs.map((c, i) => {
          const last = i === crumbs.length - 1
          return (
            <li key={c.to} className="flex min-w-0 items-center gap-1.5">
              {i > 0 && (
                <span className="text-fg-subtle">
                  <ChevronRightIcon size={14} />
                </span>
              )}
              {last ? (
                <span aria-current="page" className="truncate font-medium text-fg">
                  {c.label}
                </span>
              ) : (
                <Link to={c.to} className="truncate text-fg-muted transition-colors duration-150 ease-out hover:text-fg">
                  {c.label}
                </Link>
              )}
            </li>
          )
        })}
      </ol>
    </nav>
  )
}
