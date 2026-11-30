import { Outlet } from 'react-router'

/**
 * Login, register, verify, password reset, accept invite: one centered card on the app canvas
 * with the product mark above it (docs/UI.md §3: no marketing hero, no gradients).
 */
export function AuthLayout() {
  return (
    <div className="flex min-h-screen flex-col bg-canvas">
      <main className="flex flex-1 items-start justify-center px-4 pb-10 pt-12 sm:items-center sm:pt-10">
        <div className="w-full max-w-[420px]">
          <div className="mb-6 flex items-center justify-center gap-2.5">
            <span aria-hidden="true" className="flex h-9 w-9 items-center justify-center rounded-md bg-sidebar text-sm font-semibold text-sidebar-fg-strong">
              S
            </span>
            <span className="text-base font-semibold tracking-tight text-fg">SellerDesk</span>
          </div>
          <div className="rounded-lg border border-border bg-surface p-6 shadow-xs sm:p-8">
            <Outlet />
          </div>
        </div>
      </main>
      <footer className="pb-6 text-center text-xs text-fg-subtle">Orders, stock and COD payments for F-commerce sellers in Bangladesh</footer>
    </div>
  )
}
