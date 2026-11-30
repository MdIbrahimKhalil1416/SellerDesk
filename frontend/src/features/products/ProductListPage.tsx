import { useEffect, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Can } from '../../components/Can'
import { BoxIcon, PlusIcon, SearchIcon } from '../../components/icons'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { formatPriceRange } from '../../lib/money'
import { useDebouncedValue } from '../../lib/useDebouncedValue'
import type { ProductListParams, ProductSort, ProductStatusFilter, ProductSummary } from '../../types/product'
import { ProductStatusBadge } from './components/ProductStatusBadge'
import { ProductThumb } from './components/ProductThumb'
import { productErrorMessage } from './productErrors'
import { useCategories, useProductList } from './queries'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { TextField } from '../../components/ui/TextField'

const PAGE_SIZE = 20

const SORTS: Array<{ value: ProductSort; label: string }> = [
  { value: 'updatedAt,desc', label: 'Recently updated' },
  { value: 'createdAt,desc', label: 'Newest first' },
  { value: 'name,asc', label: 'Name A–Z' },
  { value: 'name,desc', label: 'Name Z–A' },
  { value: 'minPrice,asc', label: 'Price: low to high' },
  { value: 'minPrice,desc', label: 'Price: high to low' },
]

const STATUSES: Array<{ value: ProductStatusFilter; label: string }> = [
  { value: 'ACTIVE', label: 'Active' },
  { value: 'ARCHIVED', label: 'Archived' },
  { value: 'ALL', label: 'All' },
]

/**
 * /products. Filters, sort and page live in the URL (?q=&category=&status=&sort=&page=), so a
 * reload, the back button or a shared link shows the same list.
 */
export function ProductListPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const navigate = useNavigate()

  const params: ProductListParams = {
    q: searchParams.get('q') ?? undefined,
    category: searchParams.get('category') ?? undefined,
    status: (STATUSES.find((s) => s.value === searchParams.get('status'))?.value ?? 'ACTIVE'),
    sort: (SORTS.find((s) => s.value === searchParams.get('sort'))?.value ?? 'updatedAt,desc'),
    page: Math.max(0, Number(searchParams.get('page')) || 0),
    size: PAGE_SIZE,
  }
  const hasFilters = !!params.q || !!params.category || params.status !== 'ACTIVE'

  /** Changes URL parameters; any filter change goes back to page 1. `replace` keeps history short. */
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

  const list = useProductList(params)
  const categories = useCategories()

  function clearFilters() {
    setSearchText('')
    setSearchParams(new URLSearchParams(params.sort === 'updatedAt,desc' ? {} : { sort: params.sort }), { replace: true })
  }

  const page = list.data

  return (
    <div className="space-y-5">
      <PageHeader
        title="Products"
        description={page ? <>{page.totalElements} product{page.totalElements === 1 ? '' : 's'}</> : undefined}
        actions={
          <>
            <Can permission="PRODUCT_EDIT">
              <Button onClick={() => navigate('/products/new')}>
                <PlusIcon /> Add product
              </Button>
            </Can>
          </>
        }
        className="mb-0"
      />

      {/* Filters */}
      <div className="grid gap-3 rounded-lg border border-border bg-surface p-3 sm:grid-cols-2 lg:grid-cols-[2fr_1fr_1fr_1fr]">
        <TextField
          id="product-search"
          label="Search products"
          hideLabel
          type="search"
          value={searchText}
          onChange={(e) => setSearchText(e.target.value)}
          placeholder="Search by name or exact SKU"
          leading={<SearchIcon />}
          className="sm:col-span-2 lg:col-span-1"
        />
        <Select
          label="Category"
          hideLabel
          value={params.category ?? ''}
          onChange={(e) => setParams({ category: e.target.value })}
          options={[{ value: '', label: 'All categories' }, ...(categories.data ?? []).map((c) => ({ value: c.name, label: `${c.name} (${c.productCount})` }))]}
        />
        <Select
          label="Status"
          hideLabel
          value={params.status}
          onChange={(e) => setParams({ status: e.target.value === 'ACTIVE' ? null : e.target.value })}
          options={STATUSES.map((s) => ({ value: s.value, label: s.value === 'ALL' ? 'All statuses' : s.label }))}
        />
        <Select
          label="Sort"
          hideLabel
          value={params.sort}
          onChange={(e) => setParams({ sort: e.target.value === 'updatedAt,desc' ? null : e.target.value })}
          options={SORTS}
        />
      </div>

      {list.isPending ? (
        <ListSkeleton label="Loading products" />
      ) : list.isError ? (
        <ErrorState message={productErrorMessage(list.error, 'Could not load products.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
      ) : page && page.content.length === 0 ? (
        hasFilters ? (
          <EmptyState
            icon={<BoxIcon />}
            title="No products match"
            text="Try another search or filter."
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
            icon={<BoxIcon />}
            title="No products yet"
            text="Add your first product with its sizes, colors and prices."
            action={
              <>
                <Can permission="PRODUCT_EDIT">
                <Button onClick={() => navigate('/products/new')}>
                <PlusIcon /> Add product
                </Button>
                </Can>
              </>
            }
          />
        )
      ) : page ? (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <ProductTable products={page.content} />
          <ProductCards products={page.content} />
          <Pagination
            page={page.page}
            totalPages={page.totalPages}
            loading={list.isFetching}
            onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)}
          />
        </div>
      ) : null}
    </div>
  )
}

/** Desktop. */
function ProductTable({ products }: { products: ProductSummary[] }) {
  return (
    <div className="hidden overflow-hidden rounded-lg border border-border bg-surface md:block">
      <Table>
        <THead>
          <tr>
            <Th>Product</Th>
            <Th>Category</Th>
            <Th>Price</Th>
            <Th numeric>Variants</Th>
            <Th>Status</Th>
          </tr>
        </THead>
        <TBody>
          {products.map((p) => (
            <Tr key={p.id}>
              <Td>
                <Link to={`/products/${p.id}`} className="flex items-center gap-3 font-medium text-fg hover:text-primary">
                  <ProductThumb url={p.coverImageUrl} size={40} />
                  <span className="min-w-0 truncate">{p.name}</span>
                </Link>
              </Td>
              <Td className="text-fg-muted">{p.category ?? <span className="text-fg-subtle">—</span>}</Td>
              <Td className="whitespace-nowrap text-fg">{formatPriceRange(p.priceRange.min, p.priceRange.max)}</Td>
              <Td numeric className="text-fg-muted">
                {p.variantCount}
                {p.totalAvailable !== undefined && <span className="block text-xs text-fg-subtle">{p.totalAvailable} in stock</span>}
              </Td>
              <Td>
                <ProductStatusBadge status={p.status} />
              </Td>
            </Tr>
          ))}
        </TBody>
      </Table>
    </div>
  )
}

/** Phones: one card per product, the whole card is the link. */
function ProductCards({ products }: { products: ProductSummary[] }) {
  return (
    <ul className="space-y-2 md:hidden">
      {products.map((p) => (
        <li key={p.id}>
          <Link to={`/products/${p.id}`} className="flex gap-3 rounded-lg border border-border bg-surface p-3 active:bg-surface-muted">
            <ProductThumb url={p.coverImageUrl} size={64} />
            <div className="min-w-0 flex-1">
              <div className="flex items-start justify-between gap-2">
                <p className="truncate font-medium text-fg">{p.name}</p>
                <ProductStatusBadge status={p.status} />
              </div>
              <p className="truncate text-sm text-fg-muted">{p.category ?? 'No category'}</p>
              <p className="mt-1 text-sm">
                <span className="font-medium text-fg">{formatPriceRange(p.priceRange.min, p.priceRange.max)}</span>
                <span className="text-fg-muted">
                  {' · '}
                  {p.variantCount} variant{p.variantCount === 1 ? '' : 's'}
                </span>
              </p>
            </div>
          </Link>
        </li>
      ))}
    </ul>
  )
}


