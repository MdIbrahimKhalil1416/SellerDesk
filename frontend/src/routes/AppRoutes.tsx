import { lazy, Suspense } from 'react'
import { Navigate, Route, Routes } from 'react-router'
import { FullPageSpinner } from '../components/FullPageSpinner'
import { ForgotPasswordPage } from '../features/auth/ForgotPasswordPage'
import { LoginPage } from '../features/auth/LoginPage'
import { RegisterPage } from '../features/auth/RegisterPage'
import { ResetPasswordPage } from '../features/auth/ResetPasswordPage'
import { VerifyEmailPage } from '../features/auth/VerifyEmailPage'
import { DashboardPage } from '../features/dashboard/DashboardPage'
import { ExpenseListPage } from '../features/expenses/ExpenseListPage'
import { CodPage } from '../features/cod/CodPage'
import { SettlementDetailPage } from '../features/cod/SettlementDetailPage'
import { SettlementListPage } from '../features/cod/SettlementListPage'
import { CustomerCreatePage } from '../features/customers/CustomerCreatePage'
import { CustomerDetailPage } from '../features/customers/CustomerDetailPage'
import { CustomerListPage } from '../features/customers/CustomerListPage'
import { InventoryPage } from '../features/inventory/InventoryPage'
import { NotificationsPage } from '../features/notifications/NotificationsPage'
import { OrderCreatePage } from '../features/orders/OrderCreatePage'
import { OrderDetailPage } from '../features/orders/OrderDetailPage'
import { OrderListPage } from '../features/orders/OrderListPage'
import { VariantStockPage } from '../features/inventory/VariantStockPage'
import { ProductCreatePage } from '../features/products/ProductCreatePage'
import { ProductEditPage } from '../features/products/ProductEditPage'
import { ProductListPage } from '../features/products/ProductListPage'
import { ReturnDetailPage } from '../features/returns/ReturnDetailPage'
import { ReturnListPage } from '../features/returns/ReturnListPage'
import { SettingsPage } from '../features/settings/SettingsPage'
import { ShipmentListPage } from '../features/shipments/ShipmentListPage'
import { AcceptInvitePage } from '../features/staff/AcceptInvitePage'
import { StaffPage } from '../features/staff/StaffPage'
import { AuditLogPage } from '../features/audit/AuditLogPage'
import { SubscriptionPage } from '../features/subscription/SubscriptionPage'
import { useAuth } from '../features/auth/authContext'
import { PlatformAuditPage } from '../features/platform/PlatformAuditPage'
import { PlatformRequestsPage } from '../features/platform/PlatformRequestsPage'
import { PlatformShopDetailPage } from '../features/platform/PlatformShopDetailPage'
import { PlatformShopsPage } from '../features/platform/PlatformShopsPage'
import { PlatformStatsPage } from '../features/platform/PlatformStatsPage'
import { AppLayout } from '../layouts/AppLayout'
import { AuthLayout } from '../layouts/AuthLayout'
import { PlatformLayout } from '../layouts/PlatformLayout'
import { ProtectedRoute } from './ProtectedRoute'
import { PublicOnlyRoute } from './PublicOnlyRoute'
import { RequirePermission } from './RequirePermission'
import { RequireRole } from './RequireRole'

// Loaded on first visit: the chart library is large and most users never open this page.
const AnalyticsPage = lazy(() => import('../features/analytics/AnalyticsPage').then((m) => ({ default: m.AnalyticsPage })))
const ProfitPage = lazy(() => import('../features/profit/ProfitPage').then((m) => ({ default: m.ProfitPage })))
// Development builds only: `import.meta.env.DEV` is false in production, so Vite drops this chunk.
const DesignPage = import.meta.env.DEV ? lazy(() => import('../features/design/DesignPage').then((m) => ({ default: m.DesignPage }))) : null

export function AppRoutes() {
  return (
    <Routes>
      {/* Only for logged-out users; logged-in users are sent to the dashboard. */}
      <Route element={<PublicOnlyRoute />}>
        <Route element={<AuthLayout />}>
          <Route path="/login" element={<LoginPage />} />
          <Route path="/register" element={<RegisterPage />} />
          <Route path="/verify-email" element={<VerifyEmailPage />} />
          <Route path="/forgot-password" element={<ForgotPasswordPage />} />
          <Route path="/reset-password" element={<ResetPasswordPage />} />
        </Route>
      </Route>

      {/*
        Public for everyone, also when logged in: an invite link opened on a device where someone
        is logged in must still work (PublicOnlyRoute would redirect and lose the #token).
      */}
      <Route element={<AuthLayout />}>
        <Route path="/accept-invite" element={<AcceptInvitePage />} />
      </Route>

      {/* Only for logged-in users; others are sent to /login. */}
      <Route element={<ProtectedRoute />}>
        <Route element={<AppLayout />}>
          <Route path="/dashboard" element={<DashboardPage />} />
          {DesignPage && (
            <Route
              path="/design"
              element={
                <Suspense fallback={<FullPageSpinner />}>
                  <DesignPage />
                </Suspense>
              }
            />
          )}
          {/* Every shop user; the list holds only the types their permissions allow. */}
          <Route path="/notifications" element={<NotificationsPage />} />
          {/* Status buttons follow each order's allowedActions (status + the user's permissions). */}
          <Route element={<RequirePermission permission="ORDER_VIEW" />}>
            <Route path="/orders" element={<OrderListPage />} />
            <Route path="/orders/:id" element={<OrderDetailPage />} />
            {/* Send / cancel buttons follow ORDER_FULFILL and each shipment's allowedActions. */}
            <Route path="/shipments" element={<ShipmentListPage />} />
          </Route>
          {/* Receive / close buttons follow each return's allowedActions (status + RETURN_MANAGE). */}
          <Route element={<RequirePermission permission="RETURN_VIEW" />}>
            <Route path="/returns" element={<ReturnListPage />} />
            <Route path="/returns/:id" element={<ReturnDetailPage />} />
          </Route>
          {/* Selection, create and payment buttons need COD_MANAGE and follow each settlement's allowedActions. */}
          <Route element={<RequirePermission permission="COD_VIEW" />}>
            <Route path="/cod" element={<CodPage />} />
            <Route path="/cod/settlements" element={<SettlementListPage />} />
            <Route path="/cod/settlements/:id" element={<SettlementDetailPage />} />
          </Route>
          {/* Read-only numbers; links to COD / inventory appear only with those permissions. */}
          <Route element={<RequirePermission permission="ANALYTICS_VIEW" />}>
            <Route
              path="/analytics"
              element={
                <Suspense fallback={<FullPageSpinner />}>
                  <AnalyticsPage />
                </Suspense>
              }
            />
          </Route>
          {/* Profit numbers, margins and expense totals; reveals cost prices. */}
          <Route element={<RequirePermission permission="PROFIT_VIEW" />}>
            <Route
              path="/profit"
              element={
                <Suspense fallback={<FullPageSpinner />}>
                  <ProfitPage />
                </Suspense>
              }
            />
          </Route>
          {/* Read with PROFIT_VIEW or EXPENSE_MANAGE; add / edit / archive buttons need EXPENSE_MANAGE. */}
          <Route element={<RequirePermission anyOf={['PROFIT_VIEW', 'EXPENSE_MANAGE']} />}>
            <Route path="/expenses" element={<ExpenseListPage />} />
          </Route>
          <Route element={<RequirePermission permission="ORDER_CREATE" />}>
            <Route path="/orders/new" element={<OrderCreatePage />} />
          </Route>
          {/* Without PRODUCT_EDIT the product page is read-only; creating needs PRODUCT_EDIT. */}
          <Route element={<RequirePermission permission="PRODUCT_VIEW" />}>
            <Route path="/products" element={<ProductListPage />} />
            <Route path="/products/:id" element={<ProductEditPage />} />
          </Route>
          <Route element={<RequirePermission permission="PRODUCT_EDIT" />}>
            <Route path="/products/new" element={<ProductCreatePage />} />
          </Route>
          {/* Without STOCK_ADJUST the pages are read-only (no Restock / Adjust buttons). */}
          <Route element={<RequirePermission permission="STOCK_VIEW" />}>
            <Route path="/inventory" element={<InventoryPage />} />
            <Route path="/inventory/variants/:variantId" element={<VariantStockPage />} />
          </Route>
          {/* Without CUSTOMER_EDIT the pages are read-only; creating needs CUSTOMER_EDIT. */}
          <Route element={<RequirePermission permission="CUSTOMER_VIEW" />}>
            <Route path="/customers" element={<CustomerListPage />} />
            <Route path="/customers/:id" element={<CustomerDetailPage />} />
          </Route>
          <Route element={<RequirePermission permission="CUSTOMER_EDIT" />}>
            <Route path="/customers/new" element={<CustomerCreatePage />} />
          </Route>
          <Route element={<RequirePermission permission="STAFF_MANAGE" />}>
            <Route path="/staff" element={<StaffPage />} />
          </Route>
          <Route element={<RequirePermission permission="SHOP_SETTINGS" />}>
            <Route path="/settings" element={<SettingsPage />} />
          </Route>
          <Route path="/subscription" element={<SubscriptionPage />} />
          <Route element={<RequireRole role="SHOP_OWNER" />}>
            <Route path="/audit-logs" element={<AuditLogPage />} />
          </Route>
        </Route>

        <Route element={<RequireRole role="PLATFORM_ADMIN" />}>
          <Route element={<PlatformLayout />}>
            <Route path="/platform" element={<PlatformStatsPage />} />
            <Route path="/platform/shops" element={<PlatformShopsPage />} />
            <Route path="/platform/shops/:shopId" element={<PlatformShopDetailPage />} />
            <Route path="/platform/plan-requests" element={<PlatformRequestsPage />} />
            <Route path="/platform/audit-logs" element={<PlatformAuditPage />} />
          </Route>
        </Route>
      </Route>

      <Route path="/" element={<HomeRedirect />} />
      <Route path="*" element={<HomeRedirect />} />
    </Routes>
  )
}

function HomeRedirect() {
  const { user } = useAuth()
  return <Navigate to={user?.role === 'PLATFORM_ADMIN' ? '/platform' : '/dashboard'} replace />
}
