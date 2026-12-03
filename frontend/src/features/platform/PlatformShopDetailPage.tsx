import { useState } from 'react'
import { useParams } from 'react-router'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Card, CardBody, CardHeader, DescriptionList } from '../../components/ui/Card'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { ErrorState } from '../../components/ui/EmptyState'
import { Modal } from '../../components/ui/Modal'
import { PageHeader } from '../../components/ui/PageHeader'
import { Select } from '../../components/ui/Select'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { StatCard, StatGrid } from '../../components/ui/StatCard'
import { StatusPill } from '../../components/ui/StatusPill'
import { TextArea } from '../../components/ui/TextArea'
import { TextField } from '../../components/ui/TextField'
import { useToast } from '../../components/ui/toastContext'
import { useBreadcrumb } from '../../layouts/breadcrumbStore'
import { errorMessage } from '../../lib/apiError'
import type { Plan } from '../../types/subscription'
import { formatDateTime } from '../orders/orderLabels'
import {
  useActivatePlatformShop,
  useChangePlatformPlan,
  usePlatformShop,
  useSuspendPlatformShop,
} from './queries'

const PLAN_OPTIONS = [
  { value: 'FREE', label: 'Free' },
  { value: 'STARTER', label: 'Starter' },
  { value: 'PRO', label: 'Pro' },
]

export function PlatformShopDetailPage() {
  const { shopId = '' } = useParams()
  const toast = useToast()
  const shopQuery = usePlatformShop(shopId)

  const suspendMutation = useSuspendPlatformShop(shopId)
  const activateMutation = useActivatePlatformShop(shopId)
  const changePlanMutation = useChangePlatformPlan(shopId)

  const [suspendOpen, setSuspendOpen] = useState(false)
  const [suspendReason, setSuspendReason] = useState('')
  const [suspendError, setSuspendError] = useState<string | null>(null)

  const [activateOpen, setActivateOpen] = useState(false)

  const [planOpen, setPlanOpen] = useState(false)
  const [targetPlan, setTargetPlan] = useState<Plan>('FREE')
  const [periodDays, setPeriodDays] = useState('30')
  const [planNote, setPlanNote] = useState('')
  const [planError, setPlanError] = useState<string | null>(null)

  useBreadcrumb(shopQuery.data?.name)

  if (shopQuery.isLoading) {
    return (
      <div className="space-y-5">
        <PageHeader title="Shop details" />
        <ListSkeleton rows={5} />
      </div>
    )
  }

  if (shopQuery.isError || !shopQuery.data) {
    return (
      <div className="space-y-5">
        <PageHeader title="Shop details" />
        <ErrorState
          message={errorMessage(shopQuery.error, 'Could not load shop details.')}
          onRetry={() => void shopQuery.refetch()}
        />
      </div>
    )
  }

  const shop = shopQuery.data

  function openChangePlan() {
    setTargetPlan(shop.plan)
    setPeriodDays('30')
    setPlanNote('')
    setPlanError(null)
    setPlanOpen(true)
  }

  function submitSuspend() {
    if (!suspendReason.trim()) {
      setSuspendError('Reason is required.')
      return
    }
    setSuspendError(null)
    suspendMutation.mutate(suspendReason.trim(), {
      onSuccess: () => {
        toast.show(`${shop.name} suspended.`, 'info')
        setSuspendOpen(false)
        setSuspendReason('')
      },
      onError: (err) => setSuspendError(errorMessage(err)),
    })
  }

  function confirmActivate() {
    activateMutation.mutate(undefined, {
      onSuccess: () => {
        toast.show(`${shop.name} re-activated.`)
        setActivateOpen(false)
      },
      onError: (err) => {
        toast.show(errorMessage(err), 'error')
        setActivateOpen(false)
      },
    })
  }

  function submitPlanChange() {
    if (!planNote.trim()) {
      setPlanError('Note is required.')
      return
    }
    const parsedDays = targetPlan === 'FREE' ? undefined : Number(periodDays)
    if (targetPlan !== 'FREE' && (!Number.isInteger(parsedDays) || (parsedDays ?? 0) < 1)) {
      setPlanError('Period days must be a whole number >= 1.')
      return
    }
    setPlanError(null)
    changePlanMutation.mutate(
      { plan: targetPlan, periodDays: parsedDays, note: planNote.trim() },
      {
        onSuccess: () => {
          toast.show(`Plan changed to ${targetPlan}.`)
          setPlanOpen(false)
        },
        onError: (err) => setPlanError(errorMessage(err)),
      },
    )
  }

  return (
    <div className="space-y-6">
      <PageHeader
        title={shop.name}
        description={`Shop ID: ${shop.id}`}
        actions={
          <div className="flex flex-wrap gap-2">
            <Button variant="secondary" onClick={openChangePlan}>
              Change plan
            </Button>
            {shop.status === 'ACTIVE' ? (
              <Button variant="danger" onClick={() => setSuspendOpen(true)}>
                Suspend shop
              </Button>
            ) : (
              <Button onClick={() => setActivateOpen(true)}>Activate shop</Button>
            )}
          </div>
        }
      />

      {shop.status === 'SUSPENDED' && (
        <Alert tone="error" title="Shop suspended">
          {shop.suspendReason ? `Reason: ${shop.suspendReason}. ` : ''}
          {shop.suspendedAt ? `Suspended on ${formatDateTime(shop.suspendedAt)}.` : ''}
        </Alert>
      )}

      <StatGrid>
        <StatCard
          label="Status"
          value={
            <StatusPill tone={shop.status === 'ACTIVE' ? 'success' : 'danger'}>
              {shop.status}
            </StatusPill>
          }
        />
        <StatCard label="Plan" value={shop.plan} />
        <StatCard label="Orders" value={shop.orderCount} hint={`Month used: ${shop.usage.ORDERS_PER_MONTH ?? 0}`} />
        <StatCard
          label="Products & staff"
          value={`${shop.productCount} products`}
          hint={`${shop.staffCount} active staff`}
        />
      </StatGrid>

      <div className="grid gap-5 lg:grid-cols-2">
        <Card>
          <CardHeader title="Shop profile" divider />
          <CardBody>
            <DescriptionList
              items={[
                { label: 'Phone', value: shop.phone },
                { label: 'Email', value: shop.email ?? '—' },
                { label: 'Facebook page', value: shop.facebookPageUrl ?? '—' },
                { label: 'Created', value: formatDateTime(shop.createdAt) },
                { label: 'Last order', value: shop.lastOrderAt ? formatDateTime(shop.lastOrderAt) : '—' },
              ]}
            />
          </CardBody>
        </Card>

        <Card>
          <CardHeader title="Owner & subscription" divider />
          <CardBody>
            <DescriptionList
              items={[
                { label: 'Owner', value: shop.owner ? `${shop.owner.name} (${shop.owner.email})` : '—' },
                {
                  label: 'Owner last login',
                  value: shop.owner?.lastLoginAt ? formatDateTime(shop.owner.lastLoginAt) : '—',
                },
                { label: 'Current plan', value: `${shop.subscription.plan} (${shop.subscription.status})` },
                {
                  label: 'Period end',
                  value: shop.subscription.currentPeriodEnd
                    ? formatDateTime(shop.subscription.currentPeriodEnd)
                    : '—',
                },
              ]}
            />
          </CardBody>
        </Card>
      </div>

      <Modal
        open={suspendOpen}
        onClose={() => !suspendMutation.isPending && setSuspendOpen(false)}
        busy={suspendMutation.isPending}
        title={`Suspend ${shop.name}?`}
        description="Blocks login, refresh, and active API tokens for every user of this shop."
      >
        <div className="space-y-4">
          {suspendError && <Alert tone="error">{suspendError}</Alert>}
          <TextArea
            label="Reason"
            required
            maxLength={300}
            rows={3}
            placeholder="Reason recorded in the platform audit log"
            value={suspendReason}
            onChange={(e) => setSuspendReason(e.target.value)}
          />
          <div className="flex justify-end gap-2">
            <Button
              variant="secondary"
              disabled={suspendMutation.isPending}
              onClick={() => setSuspendOpen(false)}
            >
              Cancel
            </Button>
            <Button variant="danger" loading={suspendMutation.isPending} onClick={submitSuspend}>
              Suspend shop
            </Button>
          </div>
        </div>
      </Modal>

      <ConfirmDialog
        open={activateOpen}
        title={`Activate ${shop.name}?`}
        confirmLabel="Activate shop"
        loading={activateMutation.isPending}
        onConfirm={confirmActivate}
        onCancel={() => !activateMutation.isPending && setActivateOpen(false)}
      >
        Users of this shop will be able to log in again cleanly. Old tokens from before suspension remain revoked.
      </ConfirmDialog>

      <Modal
        open={planOpen}
        onClose={() => !changePlanMutation.isPending && setPlanOpen(false)}
        busy={changePlanMutation.isPending}
        title={`Change plan for ${shop.name}`}
      >
        <div className="space-y-4">
          {planError && <Alert tone="error">{planError}</Alert>}
          <Select
            label="Plan"
            options={PLAN_OPTIONS}
            value={targetPlan}
            onChange={(e) => setTargetPlan(e.target.value as Plan)}
          />
          {targetPlan !== 'FREE' && (
            <TextField
              label="Period length (days)"
              type="number"
              min={1}
              max={3650}
              value={periodDays}
              onChange={(e) => setPeriodDays(e.target.value)}
            />
          )}
          <TextArea
            label="Note"
            required
            maxLength={300}
            rows={2}
            placeholder="Reason for manual plan override"
            value={planNote}
            onChange={(e) => setPlanNote(e.target.value)}
          />
          <div className="flex justify-end gap-2">
            <Button
              variant="secondary"
              disabled={changePlanMutation.isPending}
              onClick={() => setPlanOpen(false)}
            >
              Cancel
            </Button>
            <Button loading={changePlanMutation.isPending} onClick={submitPlanChange}>
              Save plan
            </Button>
          </div>
        </div>
      </Modal>
    </div>
  )
}
