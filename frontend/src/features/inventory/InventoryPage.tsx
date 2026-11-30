import { useEffect, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { Can } from '../../components/Can'
import { LayersIcon, SearchIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { useDebouncedValue } from '../../lib/useDebouncedValue'
import type { InventoryListParams, InventorySort, StockRow } from '../../types/inventory'
import { usePermissions } from '../auth/usePermissions'
import { ProductThumb } from '../products/components/ProductThumb'
import { AdjustDialog, RestockDialog } from './components/StockDialogs'
import { InactiveBadge, StockStatusBadge } from './components/StockStatusBadge'
import { inventoryErrorMessage } from './inventoryErrors'
import { STOCK_FILTERS } from './labels'
import { useInventoryList } from './queries'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { TextField } from '../../components/ui/TextField'
import { PageHeader } from '../../components/ui/PageHeader'
import { Checkbox } from '../../components/ui/Checkbox'

const PAGE_SIZE = 20

const SORTS: Array<{ value: InventorySort; label: string }> = [
  { value: 'name,asc', label: 'Product name A–Z' },
  { value: 'available,asc', label: 'Lowest available first' },
]

/**
 * /inventory: one row per variant. Filters, sort and page live in the URL
 * (?q=&stockStatus=&inactive=1&sort=&page=), so reload, back and shared links keep them.
 * Restock / Adjust buttons only for STOCK_ADJUST (the backend checks again).
 */
export function InventoryPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const { can } = usePermissions()
  const canAdjust = can('STOCK_ADJUST')

  const params: InventoryListParams = {
    q: searchParams.get('q') ?? undefined,
    stockStatus: STOCK_FILTERS.find((f) => f.value === searchParams.get('stockStatus'))?.value ?? 'ALL',
    includeInactive: searchParams.get('inactive') === '1',
    sort: SORTS.find((s) => s.value === searchParams.get('sort'))?.value ?? 'name,asc',
    page: Math.max(0, Number(searchParams.get('page')) || 0),
    size: PAGE_SIZE,
  }
  const hasFilters = !!params.q || params.stockStatus !== 'ALL' || params.includeInactive

  function setParams(changes: Record<string, string | null>, resetPage = true) {
    setSearchParams(
      (current) => {
        const next = new URLSearchParams(current)
        for (const [key, value] of Object.entries(changes)) {
          if (value === null || value === '') next.delete(key)
          else next.set(key, value)
        }
        if (resetPage) next.delete('page')
        return next
      },
      { replace: true },
    )
  }

  // Search box: typing is local; the URL (and the request) follow 300 ms after the last key.
  const [searchText, setSearchText] = useState(params.q ?? '')
  const debouncedSearch = useDebouncedValue(searchText.trim(), 300)
  const urlQuery = params.q ?? ''
  useEffect(() => {
    if (debouncedSearch !== urlQuery) {
      setSearchParams(
        (current) => {
          const next = new URLSearchParams(current)
          if (debouncedSearch) next.set('q', debouncedSearch)
          else next.delete('q')
          next.delete('page')
          return next
        },
        { replace: true },
      )
    }
  }, [debouncedSearch, urlQuery, setSearchParams])

  const list = useInventoryList(params)
  const [restockRow, setRestockRow] = useState<StockRow | null>(null)
  const [adjustRow, setAdjustRow] = useState<StockRow | null>(null)
  const [success, setSuccess] = useState<string | null>(null)

  function clearFilters() {
    setSearchText('')
    setSearchParams(new URLSearchParams(params.sort === 'name,asc' ? {} : { sort: params.sort }), { replace: true })
  }

  const actions = canAdjust
    ? {
        onRestock: (row: StockRow) => {
          setSuccess(null)
          setRestockRow(row)
        },
        onAdjust: (row: StockRow) => {
          setSuccess(null)
          setAdjustRow(row)
        },
      }
    : undefined
  const page = list.data

  return (
    <div className="space-y-5">
      <PageHeader
        title="Inventory"
        description={
          <>
            Stock per variant. <span className="font-medium text-fg">Available</span> = on hand − reserved for confirmed orders.
          </>
        }
        className="mb-0"
      />

      {success && <Alert tone="success">{success}</Alert>}

      {/* Filters */}
      <div className="grid gap-3 rounded-lg border border-border bg-surface p-3 sm:grid-cols-2 lg:grid-cols-[2fr_1fr_1fr_auto] lg:items-center">
        <TextField
          id="inventory-search"
          label="Search stock"
          hideLabel
          type="search"
          value={searchText}
          onChange={(e) => setSearchText(e.target.value)}
          placeholder="Search by product name or exact SKU"
          leading={<SearchIcon />}
          className="sm:col-span-2 lg:col-span-1"
        />
        <Select
          label="Stock level"
          hideLabel
          value={params.stockStatus}
          onChange={(e) => setParams({ stockStatus: e.target.value === 'ALL' ? null : e.target.value })}
          options={STOCK_FILTERS}
        />
        <Select
          label="Sort"
          hideLabel
          value={params.sort}
          onChange={(e) => setParams({ sort: e.target.value === 'name,asc' ? null : e.target.value })}
          options={SORTS}
        />
        <Checkbox
          label="Show inactive & archived"
          checked={params.includeInactive}
          onChange={(e) => setParams({ inactive: e.target.checked ? '1' : null })}
          className="px-1"
        />
      </div>

      {list.isPending ? (
        <ListSkeleton label="Loading stock" />
      ) : list.isError ? (
        <ErrorState message={inventoryErrorMessage(list.error, 'Could not load the stock list.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
      ) : page && page.content.length === 0 ? (
        hasFilters ? (
          <EmptyState
            icon={<LayersIcon />}
            title="Nothing matches"
            text={params.stockStatus === 'ALL' ? 'Try another search or filter.' : 'Good news: no variant matches this stock level.'}
            action={
              <>
                <Button variant="secondary" onClick={clearFilters}>
                Clear filters
                </Button>
              </>
            }
          />
        ) : (
          <EmptyState
            icon={<LayersIcon />}
            title="No products yet"
            text="Stock is tracked per variant. Add a product first, then add its opening stock here."
            action={
              <>
                <Can permission="PRODUCT_EDIT">
                <Link to="/products/new" className="text-sm font-semibold text-primary hover:text-primary">
                Add a product
                </Link>
                </Can>
              </>
            }
          />
        )
      ) : page ? (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <p className="mb-2 text-sm text-fg-muted">
            {page.totalElements} variant{page.totalElements === 1 ? '' : 's'}
          </p>
          <StockTable rows={page.content} actions={actions} />
          <StockCards rows={page.content} actions={actions} />
          <Pagination
            page={page.page}
            totalPages={page.totalPages}
            loading={list.isFetching}
            onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)}
          />
        </div>
      ) : null}

      <RestockDialog row={restockRow} onClose={() => setRestockRow(null)} onDone={setSuccess} />
      <AdjustDialog row={adjustRow} onClose={() => setAdjustRow(null)} onDone={setSuccess} />
    </div>
  )
}

interface RowActions {
  onRestock: (row: StockRow) => void
  onAdjust: (row: StockRow) => void
}

function VariantCell({ row, size }: { row: StockRow; size: number }) {
  return (
    <Link to={`/inventory/variants/${row.variantId}`} className="flex min-w-0 items-center gap-3 hover:text-primary">
      <ProductThumb url={row.coverImageUrl} size={size} />
      <span className="min-w-0">
        <span className="block truncate font-medium text-fg">{row.productName}</span>
        <span className="block truncate text-xs text-fg-muted">
          {row.variantName} · {row.sku}
        </span>
      </span>
    </Link>
  )
}

function Badges({ row }: { row: StockRow }) {
  return (
    <span className="flex flex-wrap gap-1">
      <StockStatusBadge status={row.stockStatus} />
      {(!row.active || row.productStatus === 'ARCHIVED') && <InactiveBadge archived={row.productStatus === 'ARCHIVED'} />}
    </span>
  )
}

function ThresholdText({ row }: { row: StockRow }) {
  return (
    <span title={row.thresholdSource === 'SHOP' ? 'Shop default (Settings)' : 'Set on this variant'}>
      ≤ {row.lowStockThreshold}
      {row.thresholdSource === 'SHOP' && <span className="block text-xs text-fg-subtle">shop default</span>}
    </span>
  )
}

/** Desktop. */
function StockTable({ rows, actions }: { rows: StockRow[]; actions?: RowActions }) {
  return (
    <div className="hidden overflow-x-auto rounded-lg border border-border bg-surface md:block">
      <Table>
        <THead>
          <tr>
            <Th>Variant</Th>
            <Th numeric>Available</Th>
            <Th numeric>On hand</Th>
            <Th numeric>Reserved</Th>
            <Th numeric>Low at</Th>
            <Th>Status</Th>
            {actions && <Th numeric>Actions</Th>}
          </tr>
        </THead>
        <TBody>
          {rows.map((row) => (
            <Tr key={row.variantId}>
              <Td className="max-w-xs">
                <VariantCell row={row} size={40} />
              </Td>
              <Td numeric className="text-base font-semibold text-fg">{row.available}</Td>
              <Td numeric className="text-fg-muted">{row.onHand}</Td>
              <Td numeric className="text-fg-muted">{row.reserved}</Td>
              <Td numeric className="text-fg-muted">
                <ThresholdText row={row} />
              </Td>
              <Td>
                <Badges row={row} />
              </Td>
              {actions && (
                <Td numeric className="whitespace-nowrap">
                  <Button variant="ghost" className="px-2 py-1.5" onClick={() => actions.onRestock(row)}>
                    Restock
                  </Button>
                  <Button variant="ghost" className="px-2 py-1.5" onClick={() => actions.onAdjust(row)}>
                    Adjust
                  </Button>
                </Td>
              )}
            </Tr>
          ))}
        </TBody>
      </Table>
    </div>
  )
}

/** Phones: one card per variant. */
function StockCards({ rows, actions }: { rows: StockRow[]; actions?: RowActions }) {
  return (
    <ul className="space-y-2 md:hidden">
      {rows.map((row) => (
        <li key={row.variantId} className="rounded-lg border border-border bg-surface p-3">
          <div className="flex items-start justify-between gap-2">
            <VariantCell row={row} size={48} />
            <Badges row={row} />
          </div>
          <dl className="mt-3 grid grid-cols-3 gap-2 text-center">
            <Stat label="Available" value={row.available} strong />
            <Stat label="On hand" value={row.onHand} />
            <Stat label="Reserved" value={row.reserved} />
          </dl>
          {actions && (
            <div className="mt-3 grid grid-cols-2 gap-2">
              <Button variant="secondary" onClick={() => actions.onRestock(row)}>
                Restock
              </Button>
              <Button variant="secondary" onClick={() => actions.onAdjust(row)}>
                Adjust
              </Button>
            </div>
          )}
        </li>
      ))}
    </ul>
  )
}

function Stat({ label, value, strong }: { label: string; value: number; strong?: boolean }) {
  return (
    <div className="rounded-lg bg-surface-muted px-2 py-1.5">
      <dt className="text-xs text-fg-muted">{label}</dt>
      <dd className={strong ? 'text-lg font-semibold tabular-nums text-fg' : 'tabular-nums text-fg'}>{value}</dd>
    </div>
  )
}


