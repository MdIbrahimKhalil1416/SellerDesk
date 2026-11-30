import { useState } from 'react'
import { Link, useParams, useSearchParams } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { Spinner } from '../../components/ui/Spinner'
import { getApiError } from '../../lib/apiError'
import type { StockRow } from '../../types/inventory'
import { usePermissions } from '../auth/usePermissions'
import { ProductThumb } from '../products/components/ProductThumb'
import { MovementList } from './components/MovementList'
import { AdjustDialog, RestockDialog } from './components/StockDialogs'
import { InactiveBadge, StockStatusBadge } from './components/StockStatusBadge'
import { inventoryErrorMessage } from './inventoryErrors'
import { useMovements, useVariantStock } from './queries'
import { DetailSkeleton } from '../../components/ui/Skeleton'
import { ResourceError } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { useBreadcrumb } from '../../layouts/breadcrumbStore'

const HISTORY_PAGE_SIZE = 20

/** /inventory/variants/:variantId: stock numbers, threshold, actions and the full movement history. */
export function VariantStockPage() {
  const { variantId = '' } = useParams()
  const detail = useVariantStock(variantId)

  if (detail.isPending) return <DetailSkeleton label="Loading stock" />
  if (detail.isError) {
    return (
      <ResourceError
        notFound={getApiError(detail.error)?.code === 'NOT_FOUND'}
        what="stock"
        message={inventoryErrorMessage(detail.error)}
        back={{ to: '/inventory', label: 'Back to inventory' }}
        onRetry={() => void detail.refetch()}
        retrying={detail.isFetching}
      />
    )
  }
  return <VariantStock key={variantId} row={detail.data.row} />
}

function VariantStock({ row }: { row: StockRow }) {
  const { can } = usePermissions()
  const [searchParams, setSearchParams] = useSearchParams()
  const page = Math.max(0, Number(searchParams.get('page')) || 0)
  const history = useMovements({ variantId: row.variantId, page, size: HISTORY_PAGE_SIZE })
  const [dialog, setDialog] = useState<'restock' | 'adjust' | null>(null)
  const [success, setSuccess] = useState<string | null>(null)
  useBreadcrumb(`${row.productName} · ${row.variantName}`)

  function open(which: 'restock' | 'adjust') {
    setSuccess(null)
    setDialog(which)
  }

  return (
    <div className="mx-auto max-w-6xl space-y-5">
      <PageHeader
        back={{ to: '/inventory', label: 'Inventory' }}
        title={
          <span className="flex min-w-0 items-center gap-3">
            <ProductThumb url={row.coverImageUrl} size={40} />
            <span className="truncate">{row.productName}</span>
          </span>
        }
        meta={
          <>
            <StockStatusBadge status={row.stockStatus} />
            {(!row.active || row.productStatus === 'ARCHIVED') && <InactiveBadge archived={row.productStatus === 'ARCHIVED'} />}
          </>
        }
        description={`${row.variantName} · SKU ${row.sku}`}
        actions={
          can('STOCK_ADJUST') && (
            <>
              <Button onClick={() => open('restock')}>Restock</Button>
              <Button variant="secondary" onClick={() => open('adjust')}>
                Adjust
              </Button>
            </>
          )
        }
        className="mb-0"
      />

      {success && <Alert tone="success">{success}</Alert>}

      <dl className="grid grid-cols-3 gap-3">
        <Tile label="Available" value={row.available} hint="Can still be sold" strong />
        <Tile label="On hand" value={row.onHand} hint="On the shelf" />
        <Tile label="Reserved" value={row.reserved} hint="For confirmed orders" />
      </dl>

      <p className="rounded-lg border border-border bg-surface px-4 py-3 text-sm text-fg-muted">
        Shown as <span className="font-medium text-warning">low stock</span> when 1 to {row.lowStockThreshold} are available
        {row.thresholdSource === 'SHOP' ? (
          <>
            {' '}
            (the shop default
            {can('SHOP_SETTINGS') && (
              <>
                , changed in{' '}
                <Link to="/settings" className="font-medium text-primary hover:text-primary">
                  Settings
                </Link>
              </>
            )}
            ).
          </>
        ) : (
          <>
            {' '}
            (set on this variant
            {can('PRODUCT_EDIT') && (
              <>
                , changed on the{' '}
                <Link to={`/products/${row.productId}`} className="font-medium text-primary hover:text-primary">
                  product page
                </Link>
              </>
            )}
            ).
          </>
        )}
      </p>

      <section>
        <h2 className="mb-3 font-semibold text-fg">Movement history</h2>
        {history.isPending ? (
          <div className="flex items-center gap-3 py-6 text-sm text-fg-muted" role="status">
            <Spinner /> Loading history…
          </div>
        ) : history.isError ? (
          <Alert tone="error">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span>{inventoryErrorMessage(history.error, 'Could not load the history.')}</span>
              <Button variant="secondary" onClick={() => void history.refetch()}>
                Try again
              </Button>
            </div>
          </Alert>
        ) : history.data.content.length === 0 ? (
          <p className="rounded-lg border border-dashed border-border-strong bg-surface px-4 py-8 text-center text-sm text-fg-muted">
            No stock changes yet.{can('STOCK_ADJUST') ? ' Use Restock to add the opening stock.' : ''}
          </p>
        ) : (
          <div className={history.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={history.isFetching}>
            <MovementList movements={history.data.content} />
            <Pagination
              page={history.data.page}
              totalPages={history.data.totalPages}
              loading={history.isFetching}
              onPage={(p) => setSearchParams(p === 0 ? {} : { page: String(p) }, { replace: true })}
            />
          </div>
        )}
      </section>

      <RestockDialog row={dialog === 'restock' ? row : null} onClose={() => setDialog(null)} onDone={setSuccess} />
      <AdjustDialog row={dialog === 'adjust' ? row : null} onClose={() => setDialog(null)} onDone={setSuccess} />
    </div>
  )
}

function Tile({ label, value, hint, strong }: { label: string; value: number; hint: string; strong?: boolean }) {
  return (
    <div className="rounded-lg border border-border bg-surface p-3 sm:p-4">
      <dt className="text-xs font-medium uppercase tracking-wide text-fg-muted">{label}</dt>
      <dd className={strong ? 'mt-1 text-2xl font-semibold tabular-nums text-fg' : 'mt-1 text-xl font-semibold tabular-nums text-fg'}>
        {value}
      </dd>
      <p className="mt-0.5 hidden text-xs text-fg-subtle sm:block">{hint}</p>
    </div>
  )
}
