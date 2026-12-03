import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { PlanIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { Card } from '../../components/ui/Card'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { Modal } from '../../components/ui/Modal'
import { PageHeader } from '../../components/ui/PageHeader'
import { Pagination } from '../../components/ui/Pagination'
import { Select } from '../../components/ui/Select'
import { ListSkeleton } from '../../components/ui/Skeleton'
import { StatusPill, type PillTone } from '../../components/ui/StatusPill'
import { Table, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { TextArea } from '../../components/ui/TextArea'
import { useToast } from '../../components/ui/toastContext'
import { errorMessage } from '../../lib/apiError'
import { formatTaka } from '../../lib/money'
import type { PlatformPlanRequestRow } from '../../types/platform'
import type { PlanRequestStatus } from '../../types/subscription'
import { formatDateTime } from '../orders/orderLabels'
import {
  useApprovePlanRequest,
  usePlatformPlanRequests,
  useRejectPlanRequest,
} from './queries'

const PAGE_SIZE = 20

const STATUS_OPTIONS = [
  { value: 'PENDING_APPROVAL', label: 'Pending approval' },
  { value: 'APPROVED', label: 'Approved' },
  { value: 'REJECTED', label: 'Rejected' },
  { value: 'CANCELLED', label: 'Cancelled' },
  { value: 'PAYMENT_FAILED', label: 'Payment failed' },
]

const STATUS_TONES: Record<PlanRequestStatus, PillTone> = {
  PENDING_APPROVAL: 'warning',
  APPROVED: 'success',
  REJECTED: 'danger',
  PAYMENT_FAILED: 'danger',
  CANCELLED: 'neutral',
}

export function PlatformRequestsPage() {
  const [searchParams, setSearchParams] = useSearchParams()
  const toast = useToast()

  const status = searchParams.get('status') || 'PENDING_APPROVAL'
  const page = Math.max(0, Number(searchParams.get('page')) || 0)

  const requestsQuery = usePlatformPlanRequests(status, page, PAGE_SIZE)
  const approveMutation = useApprovePlanRequest()
  const rejectMutation = useRejectPlanRequest()

  const [decision, setDecision] = useState<{ mode: 'approve' | 'reject'; row: PlatformPlanRequestRow } | null>(null)
  const [note, setNote] = useState('')
  const [formError, setFormError] = useState<string | null>(null)

  function openDecision(mode: 'approve' | 'reject', row: PlatformPlanRequestRow) {
    setDecision({ mode, row })
    setNote('')
    setFormError(null)
  }

  function submitDecision() {
    if (!decision) return
    if (decision.mode === 'reject' && !note.trim()) {
      setFormError('Rejection note is required.')
      return
    }
    setFormError(null)
    if (decision.mode === 'approve') {
      approveMutation.mutate(
        { id: decision.row.id, note: note.trim() || undefined },
        {
          onSuccess: () => {
            toast.show(`Approved ${decision.row.shopName} upgrade to ${decision.row.toPlan}.`)
            setDecision(null)
          },
          onError: (err) => setFormError(errorMessage(err)),
        },
      )
    } else {
      rejectMutation.mutate(
        { id: decision.row.id, note: note.trim() },
        {
          onSuccess: () => {
            toast.show(`Rejected request and refunded ${decision.row.shopName}.`, 'info')
            setDecision(null)
          },
          onError: (err) => setFormError(errorMessage(err)),
        },
      )
    }
  }

  const busy = approveMutation.isPending || rejectMutation.isPending

  return (
    <div className="space-y-5">
      <PageHeader
        title="Upgrade requests"
        description="Oldest requests first. Approving activates the paid plan for the configured period."
      />

      <div className="max-w-xs">
        <Select
          label="Status"
          options={STATUS_OPTIONS}
          value={status}
          onChange={(e) =>
            setSearchParams((curr) => {
              const p = new URLSearchParams(curr)
              p.set('status', e.target.value)
              p.delete('page')
              return p
            })
          }
        />
      </div>

      {requestsQuery.isLoading ? (
        <ListSkeleton rows={5} />
      ) : requestsQuery.isError ? (
        <ErrorState
          message={errorMessage(requestsQuery.error, 'Could not load upgrade requests.')}
          onRetry={() => void requestsQuery.refetch()}
        />
      ) : !requestsQuery.data || requestsQuery.data.content.length === 0 ? (
        <EmptyState
          icon={<PlanIcon size={24} />}
          title="No upgrade requests"
          text="Requests matching the selected status appear here."
        />
      ) : (
        <Card>
          <Table>
            <THead>
              <Tr>
                <Th>Submitted</Th>
                <Th>Shop</Th>
                <Th>Plan change</Th>
                <Th className="text-right">Amount</Th>
                <Th>Payment</Th>
                <Th>Status</Th>
                <Th className="text-right">Action</Th>
              </Tr>
            </THead>
            <TBody>
              {requestsQuery.data.content.map((row) => (
                <Tr key={row.id}>
                  <Td className="whitespace-nowrap text-fg-muted">{formatDateTime(row.createdAt)}</Td>
                  <Td className="font-medium">
                    <Link to={`/platform/shops/${row.shopId}`} className="text-primary hover:underline">
                      {row.shopName}
                    </Link>
                  </Td>
                  <Td>
                    {row.fromPlan} → {row.toPlan}
                  </Td>
                  <Td className="text-right tabular-nums">{formatTaka(row.amount)}</Td>
                  <Td className="text-xs text-fg-muted">
                    {row.payment?.provider ?? '—'}
                    {row.payment?.reference ? ` · ${row.payment.reference}` : ''}
                  </Td>
                  <Td>
                    <StatusPill tone={STATUS_TONES[row.status]}>{row.status}</StatusPill>
                  </Td>
                  <Td className="text-right">
                    {row.status === 'PENDING_APPROVAL' ? (
                      <div className="flex justify-end gap-2">
                        <Button size="sm" onClick={() => openDecision('approve', row)}>
                          Approve
                        </Button>
                        <Button size="sm" variant="danger" onClick={() => openDecision('reject', row)}>
                          Reject
                        </Button>
                      </div>
                    ) : (
                      <span className="text-xs text-fg-muted">{row.decisionNote || '—'}</span>
                    )}
                  </Td>
                </Tr>
              ))}
            </TBody>
          </Table>

          {requestsQuery.data.totalPages > 1 && (
            <div className="border-t border-border px-4 py-3">
              <Pagination
                page={requestsQuery.data.page}
                totalPages={requestsQuery.data.totalPages}
                loading={requestsQuery.isFetching}
                onPage={(nextPage) =>
                  setSearchParams((curr) => {
                    const p = new URLSearchParams(curr)
                    if (nextPage <= 0) p.delete('page')
                    else p.set('page', String(nextPage))
                    return p
                  })
                }
              />
            </div>
          )}
        </Card>
      )}

      <Modal
        open={decision !== null}
        onClose={() => !busy && setDecision(null)}
        busy={busy}
        title={
          decision
            ? `${decision.mode === 'approve' ? 'Approve' : 'Reject'} ${decision.row.shopName} (${decision.row.toPlan})`
            : 'Review request'
        }
      >
        {decision && (
          <div className="space-y-4">
            {formError && <Alert tone="error">{formError}</Alert>}
            <TextArea
              label={decision.mode === 'approve' ? 'Approval note (optional)' : 'Rejection reason'}
              required={decision.mode === 'reject'}
              maxLength={300}
              rows={3}
              value={note}
              onChange={(e) => setNote(e.target.value)}
            />
            <div className="flex justify-end gap-2">
              <Button variant="secondary" disabled={busy} onClick={() => setDecision(null)}>
                Cancel
              </Button>
              <Button
                variant={decision.mode === 'reject' ? 'danger' : 'primary'}
                loading={busy}
                onClick={submitDecision}
              >
                {decision.mode === 'approve' ? 'Approve & activate' : 'Reject & refund'}
              </Button>
            </div>
          </div>
        )}
      </Modal>
    </div>
  )
}
