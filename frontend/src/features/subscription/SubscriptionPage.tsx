import { useState } from 'react'
import { useSearchParams } from 'react-router'
import { CheckIcon, PlanIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Card, CardBody, CardHeader } from '../../components/ui/Card'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { Modal } from '../../components/ui/Modal'
import { PageHeader } from '../../components/ui/PageHeader'
import { Pagination } from '../../components/ui/Pagination'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { StatusPill, type PillTone } from '../../components/ui/StatusPill'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { useToast } from '../../components/ui/toastContext'
import { errorMessage } from '../../lib/apiError'
import { cn } from '../../lib/cn'
import { formatTaka } from '../../lib/money'
import type { LimitType, Plan, PlanOption, PlanRequest, PlanRequestStatus } from '../../types/subscription'
import { useAuth } from '../auth/authContext'
import { formatDateTime } from '../orders/orderLabels'
import {
  useCancelUpgradeRequest,
  usePlans,
  useRequestUpgrade,
  useSubscription,
  useUpgradeRequests,
} from './queries'
import { overLimitDescriptions } from './subscriptionHelpers'

const PAGE_SIZE = 10

const PLAN_LABELS: Record<Plan, string> = {
  FREE: 'Free',
  STARTER: 'Starter',
  PRO: 'Pro',
}

const PLAN_ORDER: Record<Plan, number> = {
  FREE: 0,
  STARTER: 1,
  PRO: 2,
}

const LIMIT_META: Array<{ type: LimitType; label: string; noun: string; hint: string }> = [
  {
    type: 'ORDERS_PER_MONTH',
    label: 'Orders this month',
    noun: 'orders this month',
    hint: 'Resets on the 1st of each Dhaka month.',
  },
  {
    type: 'ACTIVE_PRODUCTS',
    label: 'Active products',
    noun: 'products',
    hint: 'Archived products do not count toward this limit.',
  },
  {
    type: 'STAFF_USERS',
    label: 'Staff seats',
    noun: 'staff members or invites',
    hint: 'Counts active staff and active pending invitations (excludes owner).',
  },
]

const REQUEST_STATUS_META: Record<PlanRequestStatus, { label: string; tone: PillTone }> = {
  PENDING_APPROVAL: { label: 'Pending approval', tone: 'warning' },
  APPROVED: { label: 'Approved', tone: 'success' },
  REJECTED: { label: 'Rejected', tone: 'danger' },
  PAYMENT_FAILED: { label: 'Payment failed', tone: 'danger' },
  CANCELLED: { label: 'Cancelled', tone: 'neutral' },
}

export function SubscriptionPage() {
  const { user } = useAuth()
  const isOwner = user?.role === 'SHOP_OWNER'
  const toast = useToast()

  const [searchParams, setSearchParams] = useSearchParams()
  const page = Math.max(0, Number(searchParams.get('page')) || 0)

  const subscriptionQuery = useSubscription()
  const plansQuery = usePlans()
  const requestsQuery = useUpgradeRequests(page, PAGE_SIZE, isOwner)

  const requestMutation = useRequestUpgrade()
  const cancelMutation = useCancelUpgradeRequest()

  const [upgradeTarget, setUpgradeTarget] = useState<PlanOption | null>(null)
  const [upgradeRequestId, setUpgradeRequestId] = useState<string>(() => crypto.randomUUID())
  const [upgradeError, setUpgradeError] = useState<string | null>(null)
  const [cancelTarget, setCancelTarget] = useState<PlanRequest | null>(null)

  function openUpgrade(option: PlanOption) {
    setUpgradeTarget(option)
    setUpgradeRequestId(crypto.randomUUID())
    setUpgradeError(null)
  }

  function submitUpgrade() {
    if (!upgradeTarget) return
    setUpgradeError(null)
    requestMutation.mutate(
      { requestId: upgradeRequestId, toPlan: upgradeTarget.plan },
      {
        onSuccess: (created) => {
          toast.show(`Upgrade request to ${PLAN_LABELS[created.toPlan]} submitted for approval.`)
          setUpgradeTarget(null)
        },
        onError: (err) => {
          setUpgradeError(errorMessage(err))
          setUpgradeRequestId(crypto.randomUUID())
        },
      },
    )
  }

  function confirmCancel() {
    if (!cancelTarget) return
    cancelMutation.mutate(cancelTarget.id, {
      onSuccess: () => {
        toast.show('Upgrade request cancelled and mock payment refunded.', 'info')
        setCancelTarget(null)
      },
      onError: (err) => {
        toast.show(errorMessage(err), 'error')
        setCancelTarget(null)
      },
    })
  }

  if (subscriptionQuery.isLoading || plansQuery.isLoading) {
    return (
      <div className="space-y-5">
        <PageHeader title="Plan & usage" description="Your current SellerDesk plan, metered limits, and upgrade requests." />
        <ListSkeleton rows={5} />
      </div>
    )
  }

  if (subscriptionQuery.isError || !subscriptionQuery.data) {
    return (
      <div className="space-y-5">
        <PageHeader title="Plan & usage" />
        <ErrorState
          message={errorMessage(subscriptionQuery.error, 'Could not load subscription details.')}
          onRetry={() => void subscriptionQuery.refetch()}
        />
      </div>
    )
  }

  const sub = subscriptionQuery.data
  const plans = plansQuery.data ?? []
  const overLimitMessages = overLimitDescriptions(sub.plan, sub.limits, sub.usage)

  return (
    <div className="space-y-6">
      <PageHeader
        title="Plan & usage"
        description="Track monthly orders, active products, and staff limits for your shop."
      />

      {sub.status === 'EXPIRED' && (
        <Alert tone="warning" title="Your paid plan expired">
          Your shop has moved back to {PLAN_LABELS[sub.plan]}. Existing data stays intact; upgrade any time to raise your limits again.
        </Alert>
      )}

      {overLimitMessages.map((msg) => (
        <Alert key={msg} tone="warning" title="Usage above plan limit">
          {msg}
        </Alert>
      ))}

      {sub.pendingRequest && (
        <Alert
          tone="info"
          title={`Upgrade to ${PLAN_LABELS[sub.pendingRequest.toPlan]} pending review`}
        >
          <div className="mt-1 flex flex-wrap items-center justify-between gap-3">
            <span>
              Paid {formatTaka(sub.pendingRequest.amount)} ({sub.pendingRequest.payment?.reference ?? 'MOCK'}).
              Submitted {formatDateTime(sub.pendingRequest.createdAt)}.
            </span>
            {isOwner && (
              <Button
                variant="secondary"
                size="sm"
                onClick={() => setCancelTarget(sub.pendingRequest)}
              >
                Cancel request
              </Button>
            )}
          </div>
        </Alert>
      )}

      <Card>
        <CardHeader
          title={
            <span className="flex items-center gap-2">
              <span>{PLAN_LABELS[sub.plan]} plan</span>
              <StatusPill tone={sub.status === 'ACTIVE' ? 'success' : 'warning'}>
                {sub.status === 'ACTIVE' ? 'Active' : 'Expired'}
              </StatusPill>
            </span>
          }
          description={
            sub.currentPeriodEnd
              ? `Current billing period ends on ${formatDateTime(sub.currentPeriodEnd)}.`
              : 'No recurring charge on the Free plan.'
          }
        />
        <CardBody>
          <div className="grid gap-4 md:grid-cols-3">
            {LIMIT_META.map((item) => {
              const limit = sub.limits[item.type] ?? 0
              const used = sub.usage[item.type] ?? 0
              const unlimited = limit < 0
              const ratio = unlimited || limit === 0 ? (used > 0 ? 1 : 0) : Math.min(1, used / limit)
              const atOrOver = !unlimited && used >= limit
              const near = !unlimited && !atOrOver && ratio >= 0.8

              return (
                <div
                  key={item.type}
                  className="rounded-md border border-border bg-surface-muted p-4"
                >
                  <div className="flex items-baseline justify-between gap-2">
                    <span className="text-sm font-medium text-fg">{item.label}</span>
                    <span className="text-sm font-semibold tabular-nums text-fg">
                      {used} / {unlimited ? 'Unlimited' : limit}
                    </span>
                  </div>
                  <div
                    className="mt-2.5 h-2 w-full overflow-hidden rounded-full bg-surface-sunken"
                    role="progressbar"
                    aria-valuenow={used}
                    aria-valuemin={0}
                    aria-valuemax={unlimited ? undefined : limit}
                    aria-label={item.label}
                  >
                    <div
                      className={cn(
                        'h-full rounded-full transition-[width] duration-200 ease-out',
                        atOrOver ? 'bg-danger' : near ? 'bg-warning' : 'bg-primary',
                      )}
                      style={{ width: `${unlimited ? (used > 0 ? 25 : 0) : Math.round(ratio * 100)}%` }}
                    />
                  </div>
                  <p className="mt-2 text-xs text-fg-muted">{item.hint}</p>
                </div>
              )
            })}
          </div>
        </CardBody>
      </Card>

      <section className="space-y-3" aria-label="Available plans">
        <h2 className="text-base font-semibold text-fg">Available plans</h2>
        <div className="grid gap-4 md:grid-cols-3">
          {plans.map((option) => {
            const isCurrent = option.plan === sub.plan
            const canUpgrade =
              isOwner &&
              !sub.pendingRequest &&
              PLAN_ORDER[option.plan] > PLAN_ORDER[sub.plan]

            return (
              <Card key={option.plan} className={cn(isCurrent && 'border-primary')}>
                <CardHeader
                  title={
                    <span className="flex items-center justify-between gap-2">
                      <span>{PLAN_LABELS[option.plan]}</span>
                      {isCurrent && <StatusPill tone="info">Current</StatusPill>}
                    </span>
                  }
                  description={
                    option.price === 0 ? '৳0 / month' : `${formatTaka(option.price)} / 30 days`
                  }
                  divider
                />
                <CardBody className="flex flex-col justify-between gap-4">
                  <ul className="space-y-2 text-sm text-fg">
                    {LIMIT_META.map((m) => {
                      const val = option.limits[m.type] ?? 0
                      return (
                        <li key={m.type} className="flex items-center gap-2">
                          <span className="text-success">
                            <CheckIcon size={15} />
                          </span>
                          <span>
                            {val < 0 ? `Unlimited ${m.noun}` : `${val} ${m.noun}`}
                          </span>
                        </li>
                      )
                    })}
                  </ul>

                  {canUpgrade ? (
                    <Button className="w-full" onClick={() => openUpgrade(option)}>
                      Upgrade to {PLAN_LABELS[option.plan]}
                    </Button>
                  ) : isOwner && PLAN_ORDER[option.plan] > PLAN_ORDER[sub.plan] && sub.pendingRequest ? (
                    <Button variant="secondary" className="w-full" disabled>
                      Request pending
                    </Button>
                  ) : null}
                </CardBody>
              </Card>
            )
          })}
        </div>
      </section>

      {isOwner && (
        <Card>
          <CardHeader
            title="Upgrade request history"
            description="Paid upgrade requests await platform admin approval before your limits change."
            divider
          />
          <CardBody className="p-0 sm:p-0">
            {requestsQuery.isLoading ? (
              <div className="p-4">
                <ListSkeleton rows={3} />
              </div>
            ) : requestsQuery.isError ? (
              <div className="p-4">
                <ErrorState
                  message={errorMessage(requestsQuery.error)}
                  onRetry={() => void requestsQuery.refetch()}
                />
              </div>
            ) : !requestsQuery.data || requestsQuery.data.content.length === 0 ? (
              <EmptyState
                icon={<PlanIcon size={24} />}
                title="No upgrade requests yet"
                text="Requests you submit to upgrade from your current plan appear here."
              />
            ) : (
              <>
                <Table>
                  <THead>
                    <Tr>
                      <Th>Submitted</Th>
                      <Th>Change</Th>
                      <Th className="text-right">Amount</Th>
                      <Th>Payment</Th>
                      <Th>Status</Th>
                      <Th>Decision</Th>
                      <Th className="text-right">Action</Th>
                    </Tr>
                  </THead>
                  <TBody>
                    {requestsQuery.data.content.map((row) => {
                      const meta = REQUEST_STATUS_META[row.status]
                      return (
                        <Tr key={row.id}>
                          <Td className="whitespace-nowrap text-fg-muted">{formatDateTime(row.createdAt)}</Td>
                          <Td className="font-medium">
                            {PLAN_LABELS[row.fromPlan]} → {PLAN_LABELS[row.toPlan]}
                          </Td>
                          <Td className="text-right tabular-nums">{formatTaka(row.amount)}</Td>
                          <Td className="text-xs text-fg-muted">
                            {row.payment?.provider ?? '—'}
                            {row.payment?.reference ? ` · ${row.payment.reference}` : ''}
                          </Td>
                          <Td>
                            <StatusPill tone={meta.tone}>{meta.label}</StatusPill>
                          </Td>
                          <Td className="text-xs text-fg-muted">
                            {row.decisionNote || (row.decidedByName ? `Reviewed by ${row.decidedByName}` : '—')}
                          </Td>
                          <Td className="text-right">
                            {row.status === 'PENDING_APPROVAL' ? (
                              <Button
                                size="sm"
                                variant="secondary"
                                onClick={() => setCancelTarget(row)}
                              >
                                Cancel
                              </Button>
                            ) : (
                              <span className="text-xs text-fg-subtle">—</span>
                            )}
                          </Td>
                        </Tr>
                      )
                    })}
                  </TBody>
                </Table>
                {requestsQuery.data.totalPages > 1 && (
                  <div className="border-t border-border px-4 py-3">
                    <Pagination
                      page={requestsQuery.data.page}
                      totalPages={requestsQuery.data.totalPages}
                      loading={requestsQuery.isFetching}
                      onPage={(next: number) =>
                        setSearchParams((curr) => {
                          const p = new URLSearchParams(curr)
                          if (next <= 0) p.delete('page')
                          else p.set('page', String(next))
                          return p
                        })
                      }
                    />
                  </div>
                )}
              </>
            )}
          </CardBody>
        </Card>
      )}

      <Modal
        open={upgradeTarget !== null}
        onClose={() => !requestMutation.isPending && setUpgradeTarget(null)}
        busy={requestMutation.isPending}
        title={upgradeTarget ? `Upgrade to ${PLAN_LABELS[upgradeTarget.plan]}` : 'Upgrade plan'}
        description="Complete mock payment to submit your upgrade request for platform approval."
      >
        {upgradeTarget && (
          <div className="space-y-4">
            {upgradeError && <Alert tone="error">{upgradeError}</Alert>}
            <div className="rounded-md border border-border bg-surface-muted p-3 text-sm">
              <div className="flex items-center justify-between">
                <span className="text-fg-muted">Target plan</span>
                <span className="font-semibold text-fg">{PLAN_LABELS[upgradeTarget.plan]}</span>
              </div>
              <div className="mt-1.5 flex items-center justify-between">
                <span className="text-fg-muted">Charge (30 days)</span>
                <span className="font-semibold tabular-nums text-fg">{formatTaka(upgradeTarget.price)}</span>
              </div>
              <div className="mt-1.5 flex items-center justify-between">
                <span className="text-fg-muted">Payment method</span>
                <span className="text-fg">Mock payment gateway</span>
              </div>
            </div>
            <Alert tone="info">
              Your current limits stay active until a platform admin approves this request.
            </Alert>
            <div className="flex justify-end gap-2">
              <Button
                variant="secondary"
                disabled={requestMutation.isPending}
                onClick={() => setUpgradeTarget(null)}
              >
                Cancel
              </Button>
              <Button loading={requestMutation.isPending} onClick={submitUpgrade}>
                Pay {formatTaka(upgradeTarget.price)} &amp; request upgrade
              </Button>
            </div>
          </div>
        )}
      </Modal>

      <ConfirmDialog
        open={cancelTarget !== null}
        title="Cancel upgrade request?"
        confirmLabel="Cancel request"
        danger
        loading={cancelMutation.isPending}
        onConfirm={confirmCancel}
        onCancel={() => !cancelMutation.isPending && setCancelTarget(null)}
      >
        This cancels your pending upgrade request to{' '}
        {cancelTarget ? PLAN_LABELS[cancelTarget.toPlan] : ''} and triggers a mock refund.
      </ConfirmDialog>
    </div>
  )
}
