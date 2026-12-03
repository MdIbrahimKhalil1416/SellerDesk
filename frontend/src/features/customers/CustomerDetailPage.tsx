import { useState, type FormEvent } from 'react'
import { Link, useParams } from 'react-router'
import { ArrowLeftIcon, PlusIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { fieldErrorsOf, getApiError } from '../../lib/apiError'
import { formatTaka } from '../../lib/money'
import { useUnsavedChangesGuard } from '../../lib/useUnsavedChangesGuard'
import type { Customer, CustomerAddress } from '../../types/customer'
import { usePermissions } from '../auth/usePermissions'
import { AddressDialog } from './components/AddressDialog'
import { CustomerRiskSection } from './components/CustomerRiskSection'
import { CustomerStatusBadge, TagChips } from './components/CustomerStatusBadge'
import { ProfileFields } from './components/ProfileFields'
import {
  addressFormOf,
  addressRequest,
  MAX_ADDRESSES,
  profileFieldErrors,
  profileRequest,
  validateProfile,
  ZONE_LABELS,
  type ProfileErrors,
  type ProfileForm,
} from './customerForm'
import { customerErrorMessage } from './customerErrors'
import { useChangeCustomerStatus, useCustomer, useRemoveAddress, useSaveAddress, useUpdateCustomer } from './queries'
import { DetailSkeleton } from '../../components/ui/Skeleton'
import { ResourceError } from '../../components/ui/EmptyState'
import { useBreadcrumb } from '../../layouts/breadcrumbStore'

/** /customers/:id. Read-only without CUSTOMER_EDIT. */
export function CustomerDetailPage() {
  const { id = '' } = useParams()
  const customer = useCustomer(id)

  if (customer.isPending) return <DetailSkeleton label="Loading customer" />
  if (customer.isError) {
    return (
      <ResourceError
        notFound={getApiError(customer.error)?.code === 'NOT_FOUND'}
        what="customer"
        message={customerErrorMessage(customer.error)}
        back={{ to: '/customers', label: 'Back to customers' }}
        onRetry={() => void customer.refetch()}
        retrying={customer.isFetching}
      />
    )
  }
  return <CustomerDetail key={customer.data.id} customer={customer.data} />
}

function CustomerDetail({ customer }: { customer: Customer }) {
  const { can } = usePermissions()
  const canEdit = can('CUSTOMER_EDIT')
  const [editing, setEditing] = useState(false)
  const [message, setMessage] = useState<{ tone: 'success' | 'error'; text: string } | null>(null)
  useBreadcrumb(customer.name)

  return (
    <div className="mx-auto max-w-4xl space-y-5">
      <Link to="/customers" className="inline-flex items-center gap-1 text-[13px] font-medium text-fg-muted hover:text-fg">
        <ArrowLeftIcon size={14} /> Customers
      </Link>

      {message && <Alert tone={message.tone}>{message.text}</Alert>}
      {customer.status === 'ARCHIVED' && (
        <Alert tone="info">This customer is archived: hidden from the customer list. A new order with this phone restores it automatically.</Alert>
      )}

      {editing ? (
        <ProfileEditForm
          customer={customer}
          onDone={(text) => {
            setEditing(false)
            if (text) setMessage({ tone: 'success', text })
          }}
        />
      ) : (
        <ProfileView customer={customer} canEdit={canEdit} onEdit={() => {
          setMessage(null)
          setEditing(true)
        }} onMessage={setMessage} />
      )}

      <StatsTiles customer={customer} />
      <CustomerRiskSection customer={customer} />
      <AddressesSection customer={customer} canEdit={canEdit} />
    </div>
  )
}

// ==== Profile ===============================================================================

function ProfileView({ customer, canEdit, onEdit, onMessage }: {
  customer: Customer
  canEdit: boolean
  onEdit: () => void
  onMessage: (m: { tone: 'success' | 'error'; text: string } | null) => void
}) {
  const changeStatus = useChangeCustomerStatus(customer.id)
  const [confirmArchive, setConfirmArchive] = useState(false)
  const archived = customer.status === 'ARCHIVED'

  function setStatus(status: 'ACTIVE' | 'ARCHIVED') {
    onMessage(null)
    changeStatus.mutate(
      { status, version: customer.version },
      {
        onSuccess: () => onMessage({ tone: 'success', text: status === 'ARCHIVED' ? 'Customer archived.' : 'Customer restored.' }),
        onError: (e) => onMessage({ tone: 'error', text: customerErrorMessage(e) }),
        onSettled: () => setConfirmArchive(false),
      },
    )
  }

  return (
    <section className="rounded-lg border border-border bg-surface p-4 sm:p-5">
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-2">
            <h1 className="truncate text-xl font-semibold tracking-tight text-fg">{customer.name}</h1>
            <CustomerStatusBadge status={customer.status} />
          </div>
          <p className="mt-1 text-sm tabular-nums text-fg">
            <a href={`tel:${customer.phone}`} className="hover:text-primary">
              {customer.phone}
            </a>
            {customer.altPhone && (
              <>
                {' · '}
                <a href={`tel:${customer.altPhone}`} className="text-fg-muted hover:text-primary">
                  {customer.altPhone}
                </a>
              </>
            )}
          </p>
          <div className="mt-2">
            <TagChips tags={customer.tags} />
          </div>
        </div>
        {canEdit && (
          <div className="flex gap-2">
            <Button variant="secondary" onClick={onEdit}>
              Edit
            </Button>
            {archived ? (
              <Button variant="secondary" loading={changeStatus.isPending} onClick={() => setStatus('ACTIVE')}>
                Restore
              </Button>
            ) : (
              <Button variant="ghost" className="text-danger hover:bg-danger-soft" onClick={() => setConfirmArchive(true)}>
                Archive
              </Button>
            )}
          </div>
        )}
      </div>

      {(customer.note || customer.facebookProfileUrl) && (
        <dl className="mt-4 space-y-2 border-t border-border pt-4 text-sm">
          {customer.note && (
            <div>
              <dt className="text-xs font-medium uppercase tracking-wide text-fg-muted">Note</dt>
              <dd className="whitespace-pre-line text-fg">{customer.note}</dd>
            </div>
          )}
          {customer.facebookProfileUrl && (
            <div>
              <dt className="text-xs font-medium uppercase tracking-wide text-fg-muted">Facebook</dt>
              <dd>
                <a href={customer.facebookProfileUrl} target="_blank" rel="noopener noreferrer" className="break-all text-primary hover:text-primary">
                  {customer.facebookProfileUrl}
                </a>
              </dd>
            </div>
          )}
        </dl>
      )}

      <ConfirmDialog
        open={confirmArchive}
        title="Archive this customer?"
        confirmLabel="Archive"
        danger
        loading={changeStatus.isPending}
        onConfirm={() => setStatus('ARCHIVED')}
        onCancel={() => setConfirmArchive(false)}
      >
        The customer is hidden from the list. Their order history stays, and you can restore them at any time.
      </ConfirmDialog>
    </section>
  )
}

function profileOf(c: Customer): ProfileForm {
  return {
    name: c.name,
    phone: c.phone,
    altPhone: c.altPhone ?? '',
    facebookProfileUrl: c.facebookProfileUrl ?? '',
    note: c.note ?? '',
    tags: c.tags.join(', '),
  }
}

function ProfileEditForm({ customer, onDone }: { customer: Customer; onDone: (message?: string) => void }) {
  const update = useUpdateCustomer(customer.id)
  const [form, setForm] = useState<ProfileForm>(() => profileOf(customer))
  const [errors, setErrors] = useState<ProfileErrors>({})
  const [formError, setFormError] = useState<string | null>(null)
  const original = profileOf(customer)
  const dirty = (Object.keys(form) as Array<keyof ProfileForm>).some((k) => form[k].trim() !== original[k].trim())
  const guard = useUnsavedChangesGuard(dirty && !update.isPending)

  function onSubmit(event: FormEvent) {
    event.preventDefault()
    setFormError(null)
    const clientErrors = validateProfile(form)
    setErrors(clientErrors)
    if (Object.keys(clientErrors).length > 0) return
    update.mutate(
      { ...profileRequest(form), version: customer.version },
      {
        onSuccess: () => onDone('Customer saved.'),
        onError: (e) => {
          setErrors(profileFieldErrors(fieldErrorsOf(e)))
          setFormError(customerErrorMessage(e, 'Could not save the customer.'))
        },
      },
    )
  }

  return (
    <form onSubmit={onSubmit} noValidate className="space-y-4 rounded-lg border border-border bg-surface p-4 sm:p-5">
      <h2 className="font-semibold text-fg">Edit customer</h2>
      {formError && <Alert tone="error">{formError}</Alert>}
      <ProfileFields
        value={form}
        onChange={(field, v) => {
          setForm((f) => ({ ...f, [field]: v }))
          setErrors((e) => ({ ...e, [field]: undefined }))
        }}
        errors={errors}
      />
      <div className="flex justify-end gap-2">
        <Button variant="secondary" onClick={() => onDone()} disabled={update.isPending}>
          Cancel
        </Button>
        <Button type="submit" loading={update.isPending} disabled={!dirty}>
          Save
        </Button>
      </div>
      <ConfirmDialog open={guard.pendingPath !== null} title="Leave without saving?" confirmLabel="Leave" danger onConfirm={guard.leave} onCancel={guard.stay}>
        You have changes that are not saved. If you leave this page, they are lost.
      </ConfirmDialog>
    </form>
  )
}

// ==== Counters ==============================================================================

function StatsTiles({ customer }: { customer: Customer }) {
  const s = customer.stats
  const last = s.lastOrderAt ? new Date(s.lastOrderAt).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' }) : '—'
  return (
    <section>
      <h2 className="mb-3 font-semibold text-fg">Orders</h2>
      <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4 lg:grid-cols-7">
        <Tile label="Total" value={String(s.totalOrders)} />
        <Tile label="Delivered" value={String(s.deliveredOrders)} />
        <Tile label="Returned" value={String(s.returnedOrders)} warn={s.returnedOrders > 0} hint="Not delivered" />
        <Tile
          label="Returned later"
          value={String(s.returnedAfterDeliveryOrders ?? 0)}
          warn={(s.returnedAfterDeliveryOrders ?? 0) > 0}
          hint="After delivery"
        />
        <Tile label="Cancelled" value={String(s.cancelledOrders)} warn={s.cancelledOrders > 0} />
        <Tile label="Spent" value={formatTaka(s.totalSpent)} hint="Delivered orders" />
        <Tile label="Last order" value={last} />
      </dl>
    </section>
  )
}

function Tile({ label, value, hint, warn }: { label: string; value: string; hint?: string; warn?: boolean }) {
  return (
    <div className="rounded-lg border border-border bg-surface p-3">
      <dt className="text-xs font-medium uppercase tracking-wide text-fg-muted">{label}</dt>
      <dd className={warn ? 'mt-1 text-lg font-semibold tabular-nums text-warning' : 'mt-1 text-lg font-semibold tabular-nums text-fg'}>{value}</dd>
      {hint && <p className="text-xs text-fg-subtle">{hint}</p>}
    </div>
  )
}

// ==== Addresses =============================================================================

function AddressesSection({ customer, canEdit }: { customer: Customer; canEdit: boolean }) {
  const [dialog, setDialog] = useState<{ address?: CustomerAddress } | null>(null)
  const [toRemove, setToRemove] = useState<CustomerAddress | null>(null)
  const [error, setError] = useState<string | null>(null)
  const remove = useRemoveAddress(customer.id)
  const save = useSaveAddress(customer.id)
  const full = customer.addresses.length >= MAX_ADDRESSES

  function makeDefault(address: CustomerAddress) {
    setError(null)
    save.mutate(
      { addressId: address.addressId, body: { ...addressRequest(addressFormOf(address)), isDefault: true } },
      { onError: (e) => setError(customerErrorMessage(e)) },
    )
  }

  function confirmRemove() {
    if (!toRemove) return
    setError(null)
    remove.mutate(toRemove.addressId, {
      onError: (e) => setError(customerErrorMessage(e)),
      onSettled: () => setToRemove(null),
    })
  }

  return (
    <section>
      <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
        <h2 className="font-semibold text-fg">
          Addresses <span className="text-sm font-normal text-fg-muted">({customer.addresses.length} of {MAX_ADDRESSES})</span>
        </h2>
        {canEdit && (
          <Button variant="secondary" onClick={() => setDialog({})} disabled={full} title={full ? 'Remove an address first' : undefined}>
            <PlusIcon /> Add address
          </Button>
        )}
      </div>
      {error && <Alert tone="error" className="mb-3">{error}</Alert>}

      {customer.addresses.length === 0 ? (
        <p className="rounded-lg border border-dashed border-border-strong bg-surface px-4 py-8 text-center text-sm text-fg-muted">
          No address yet.{canEdit ? ' Add one to pre-fill new orders.' : ''}
        </p>
      ) : (
        <ul className="grid gap-3 sm:grid-cols-2">
          {customer.addresses.map((a) => (
            <li key={a.addressId} className="rounded-lg border border-border bg-surface p-4 text-sm">
              <div className="flex items-start justify-between gap-2">
                <p className="font-medium text-fg">{a.label ?? 'Address'}</p>
                {a.isDefault && <span className="rounded-full bg-primary-solid px-2 py-0.5 text-xs font-semibold text-fg-on-solid">Default</span>}
              </div>
              <p className="mt-1 text-fg">{a.line}</p>
              <p className="text-fg-muted">{[a.area, a.district].filter(Boolean).join(', ')}</p>
              <p className="text-xs text-fg-muted">{ZONE_LABELS[a.zone]}</p>
              {a.note && <p className="mt-1 text-xs text-fg-muted">Landmark: {a.note}</p>}
              {canEdit && (
                <div className="mt-3 flex flex-wrap gap-1">
                  <Button variant="ghost" className="px-2 py-1.5" onClick={() => setDialog({ address: a })}>
                    Edit
                  </Button>
                  {!a.isDefault && (
                    <Button variant="ghost" className="px-2 py-1.5" loading={save.isPending && save.variables?.addressId === a.addressId} onClick={() => makeDefault(a)}>
                      Make default
                    </Button>
                  )}
                  <Button variant="ghost" className="px-2 py-1.5 text-danger hover:bg-danger-soft" onClick={() => setToRemove(a)}>
                    Remove
                  </Button>
                </div>
              )}
            </li>
          ))}
        </ul>
      )}

      <AddressDialog
        open={dialog !== null}
        customerId={customer.id}
        address={dialog?.address}
        isFirst={customer.addresses.length === 0}
        onClose={() => setDialog(null)}
      />
      <ConfirmDialog
        open={toRemove !== null}
        title="Remove this address?"
        confirmLabel="Remove"
        danger
        loading={remove.isPending}
        onConfirm={confirmRemove}
        onCancel={() => setToRemove(null)}
      >
        {toRemove?.isDefault && customer.addresses.length > 1
          ? 'This is the default address. The oldest remaining address becomes the default.'
          : 'Past orders keep their own copy of the address.'}
      </ConfirmDialog>
    </section>
  )
}
