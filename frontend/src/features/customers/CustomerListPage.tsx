import { useEffect, useState } from 'react'
import { Link, useNavigate, useSearchParams } from 'react-router'
import { Can } from '../../components/Can'
import { PlusIcon, SearchIcon, UsersIcon } from '../../components/icons'
import { Button } from '../../components/ui/Button'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { formatTaka } from '../../lib/money'
import { useDebouncedValue } from '../../lib/useDebouncedValue'
import type { CustomerListParams, CustomerSort, CustomerStatusFilter, CustomerSummary } from '../../types/customer'
import { CustomerStatusBadge, TagChips } from './components/CustomerStatusBadge'
import { customerErrorMessage } from './customerErrors'
import { useCustomerList, useCustomerTags } from './queries'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { PageHeader } from '../../components/ui/PageHeader'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { TextField } from '../../components/ui/TextField'

const PAGE_SIZE = 20

const SORTS: Array<{ value: CustomerSort; label: string }> = [
  { value: 'createdAt,desc', label: 'Newest first' },
  { value: 'name,asc', label: 'Name A–Z' },
  { value: 'lastOrderAt,desc', label: 'Recent orders first' },
]

const STATUSES: Array<{ value: CustomerStatusFilter; label: string }> = [
  { value: 'ACTIVE', label: 'Active customers' },
  { value: 'ARCHIVED', label: 'Archived' },
  { value: 'ALL', label: 'All customers' },
]

/**
 * /customers. Filters, sort and page live in the URL (?q=&tag=&status=&sort=&page=). Search: a
 * name prefix, or phone digits (start of the number, or its last 4+ digits).
 */
export function CustomerListPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const navigate = useNavigate()

  const params: CustomerListParams = {
    q: searchParams.get('q') ?? undefined,
    tag: searchParams.get('tag') ?? undefined,
    status: STATUSES.find((s) => s.value === searchParams.get('status'))?.value ?? 'ACTIVE',
    sort: SORTS.find((s) => s.value === searchParams.get('sort'))?.value ?? 'createdAt,desc',
    page: Math.max(0, Number(searchParams.get('page')) || 0),
    size: PAGE_SIZE,
  }
  const hasFilters = !!params.q || !!params.tag || params.status !== 'ACTIVE'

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

  const list = useCustomerList(params)
  const tags = useCustomerTags()

  function clearFilters() {
    setSearchText('')
    setSearchParams(new URLSearchParams(params.sort === 'createdAt,desc' ? {} : { sort: params.sort }), { replace: true })
  }

  const page = list.data

  return (
    <div className="space-y-5">
      <PageHeader
        title="Customers"
        description={page ? <>{page.totalElements} customer{page.totalElements === 1 ? '' : 's'}</> : undefined}
        actions={
          <>
            <Can permission="CUSTOMER_EDIT">
              <Button onClick={() => navigate('/customers/new')}>
                <PlusIcon /> Add customer
              </Button>
            </Can>
          </>
        }
        className="mb-0"
      />

      <div className="grid gap-3 rounded-lg border border-border bg-surface p-3 sm:grid-cols-2 lg:grid-cols-[2fr_1fr_1fr_1fr]">
        <TextField
          id="customer-search"
          label="Search customers"
          hideLabel
          type="search"
          inputMode="search"
          value={searchText}
          onChange={(e) => setSearchText(e.target.value)}
          placeholder="Name, phone or last 4 digits"
          leading={<SearchIcon />}
          className="sm:col-span-2 lg:col-span-1"
        />
        <Select
          label="Tag"
          hideLabel
          value={params.tag ?? ''}
          onChange={(e) => setParams({ tag: e.target.value })}
          options={[{ value: '', label: 'All tags' }, ...(tags.data ?? []).map((t) => ({ value: t.name, label: `${t.name} (${t.customerCount})` }))]}
        />
        <Select label="Status" hideLabel value={params.status} onChange={(e) => setParams({ status: e.target.value === 'ACTIVE' ? null : e.target.value })} options={STATUSES} />
        <Select label="Sort" hideLabel value={params.sort} onChange={(e) => setParams({ sort: e.target.value === 'createdAt,desc' ? null : e.target.value })} options={SORTS} />
      </div>

      {list.isPending ? (
        <ListSkeleton label="Loading customers" />
      ) : list.isError ? (
        <ErrorState message={customerErrorMessage(list.error, 'Could not load customers.')} onRetry={() => void list.refetch()} retrying={list.isFetching} />
      ) : page && page.content.length === 0 ? (
        hasFilters ? (
          <EmptyState
            icon={<UsersIcon />}
            title="No customers match"
            text="Try another name, phone number or filter."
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
            icon={<UsersIcon />}
            title="No customers yet"
            text="Customers are also added automatically when you take an order."
            action={
              <>
                <Can permission="CUSTOMER_EDIT">
                <Button onClick={() => navigate('/customers/new')}>
                <PlusIcon /> Add customer
                </Button>
                </Can>
              </>
            }
          />
        )
      ) : page ? (
        <div className={list.isFetching ? 'opacity-60 transition-opacity' : undefined} aria-busy={list.isFetching}>
          <CustomerTable customers={page.content} />
          <CustomerCards customers={page.content} />
          <Pagination page={page.page} totalPages={page.totalPages} loading={list.isFetching} onPage={(p) => setParams({ page: p === 0 ? null : String(p) }, false)} />
        </div>
      ) : null}
    </div>
  )
}

function place(c: CustomerSummary): string {
  if (!c.defaultAddress) return '—'
  return [c.defaultAddress.area, c.defaultAddress.district].filter(Boolean).join(', ')
}

function CustomerTable({ customers }: { customers: CustomerSummary[] }) {
  return (
    <div className="hidden overflow-x-auto rounded-lg border border-border bg-surface md:block">
      <Table>
        <THead>
          <tr>
            <Th>Customer</Th>
            <Th>Phone</Th>
            <Th>Area</Th>
            <Th numeric>Orders</Th>
            <Th numeric>Spent</Th>
            <Th>Tags</Th>
          </tr>
        </THead>
        <TBody>
          {customers.map((c) => (
            <Tr key={c.id}>
              <Td>
                <Link to={`/customers/${c.id}`} className="flex items-center gap-2 font-medium text-fg hover:text-primary">
                  <span className="truncate">{c.name}</span>
                  <CustomerStatusBadge status={c.status} />
                </Link>
              </Td>
              <Td className="whitespace-nowrap text-fg">
                {c.phone}
                {c.altPhone && <span className="block text-xs text-fg-subtle">{c.altPhone}</span>}
              </Td>
              <Td className="text-fg-muted">{place(c)}</Td>
              <Td numeric className="text-fg">
                {c.stats.totalOrders}
                {c.stats.returnedOrders > 0 && <span className="block text-xs text-warning">{c.stats.returnedOrders} returned</span>}
              </Td>
              <Td numeric className="whitespace-nowrap text-fg">{formatTaka(c.stats.totalSpent)}</Td>
              <Td>
                <TagChips tags={c.tags} />
              </Td>
            </Tr>
          ))}
        </TBody>
      </Table>
    </div>
  )
}

function CustomerCards({ customers }: { customers: CustomerSummary[] }) {
  return (
    <ul className="space-y-2 md:hidden">
      {customers.map((c) => (
        <li key={c.id}>
          <Link to={`/customers/${c.id}`} className="block rounded-lg border border-border bg-surface p-3 active:bg-surface-muted">
            <div className="flex items-start justify-between gap-2">
              <p className="truncate font-medium text-fg">{c.name}</p>
              <CustomerStatusBadge status={c.status} />
            </div>
            <p className="text-sm tabular-nums text-fg-muted">{c.phone}</p>
            <p className="mt-1 text-sm text-fg-muted">
              {place(c)} · {c.stats.totalOrders} order{c.stats.totalOrders === 1 ? '' : 's'} · {formatTaka(c.stats.totalSpent)}
            </p>
            {c.tags.length > 0 && (
              <div className="mt-2">
                <TagChips tags={c.tags} />
              </div>
            )}
          </Link>
        </li>
      ))}
    </ul>
  )
}


