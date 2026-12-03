import { useState, type FormEvent } from 'react'
import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import { Card, CardBody, CardHeader } from '../../../components/ui/Card'
import { DialogActions, Modal } from '../../../components/ui/Modal'
import { RiskBadge } from '../../../components/ui/RiskBadge'
import { Select } from '../../../components/ui/Select'
import { Skeleton } from '../../../components/ui/Skeleton'
import { TextArea } from '../../../components/ui/TextArea'
import { errorMessage, fieldErrorsOf } from '../../../lib/apiError'
import type { Customer, RiskFlagType } from '../../../types/customer'
import { useAuth } from '../../auth/authContext'
import { useCustomerRisk, useSetRiskFlag } from '../queries'

const FLAG_OPTIONS: Array<{ value: RiskFlagType; label: string }> = [
  { value: 'NONE', label: 'None (automatic score only)' },
  { value: 'REQUIRE_ADVANCE', label: 'Require advance payment' },
  { value: 'BLOCKED', label: 'Blocked from new orders' },
]

export function CustomerRiskSection({ customer }: { customer: Customer }) {
  const { user } = useAuth()
  const isOwner = user?.role === 'SHOP_OWNER'
  const risk = useCustomerRisk(customer.id)
  const [modalOpen, setModalOpen] = useState(false)

  const currentFlag = customer.riskFlag

  return (
    <Card>
      <CardHeader
        title="Risk score"
        description="Based only on this shop's order and return history."
        actions={
          <div className="flex items-center gap-2">
            {risk.data && <RiskBadge level={risk.data.level} score={risk.data.score} />}
            {isOwner && (
              <Button variant="secondary" size="sm" onClick={() => setModalOpen(true)}>
                {currentFlag ? 'Change flag' : 'Set flag'}
              </Button>
            )}
          </div>
        }
      />
      <CardBody className="space-y-3">
        {currentFlag && (
          <Alert tone={currentFlag.flag === 'BLOCKED' ? 'error' : 'warning'}>
            <strong>
              {currentFlag.flag === 'BLOCKED' ? 'Blocked:' : 'Advance required:'}
            </strong>{' '}
            {currentFlag.reason}
            {currentFlag.setByName ? ` (by ${currentFlag.setByName})` : ''}
          </Alert>
        )}

        {risk.isPending ? (
          <Skeleton className="h-12 w-full" />
        ) : risk.isError ? (
          <Alert tone="error">{errorMessage(risk.error, 'Could not load risk score.')}</Alert>
        ) : risk.data.reasons.length === 0 ? (
          <p className="text-sm text-fg-muted">No risk factors matched for this customer.</p>
        ) : (
          <ul className="space-y-1.5 text-sm">
            {risk.data.reasons.map((r) => (
              <li key={r.code} className="flex items-baseline justify-between gap-3">
                <span className="text-fg">{r.text}</span>
                {r.weight > 0 && (
                  <span className="shrink-0 tabular-nums text-xs font-medium text-fg-muted">+{r.weight}</span>
                )}
              </li>
            ))}
          </ul>
        )}
      </CardBody>

      {modalOpen && (
        <RiskFlagDialog customer={customer} onClose={() => setModalOpen(false)} />
      )}
    </Card>
  )
}

function RiskFlagDialog({ customer, onClose }: { customer: Customer; onClose: () => void }) {
  const mutation = useSetRiskFlag(customer.id)
  const [flag, setFlag] = useState<RiskFlagType>(customer.riskFlag?.flag ?? 'NONE')
  const [reason, setReason] = useState(customer.riskFlag?.reason ?? '')
  const [touched, setTouched] = useState(false)

  const trimmed = reason.trim()
  const reasonError = flag !== 'NONE' && !trimmed ? 'Enter a reason for this flag' : trimmed.length > 300 ? 'At most 300 characters' : undefined
  const serverFields = mutation.isError ? fieldErrorsOf(mutation.error) : {}
  const serverError = mutation.isError ? errorMessage(mutation.error, 'Could not update the risk flag.') : null

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    setTouched(true)
    if (reasonError) return
    mutation.mutate(
      { flag, reason: flag === 'NONE' ? undefined : trimmed },
      { onSuccess: onClose },
    )
  }

  return (
    <Modal open title="Customer risk flag" onClose={onClose} busy={mutation.isPending}>
      <form onSubmit={onSubmit} noValidate className="space-y-4">
        {serverError && <Alert tone="error">{serverError}</Alert>}
        <Select
          label="Flag"
          value={flag}
          onChange={(e) => setFlag(e.target.value as RiskFlagType)}
          options={FLAG_OPTIONS}
          disabled={mutation.isPending}
        />
        {flag !== 'NONE' && (
          <TextArea
            label="Reason"
            rows={3}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="e.g. Refused 2 COD deliveries without notice"
            error={(touched ? reasonError : undefined) ?? serverFields.reason}
            disabled={mutation.isPending}
            required
          />
        )}
        <DialogActions>
          <Button variant="secondary" onClick={onClose} disabled={mutation.isPending}>
            Cancel
          </Button>
          <Button type="submit" variant={flag === 'BLOCKED' ? 'danger' : 'primary'} loading={mutation.isPending}>
            Save flag
          </Button>
        </DialogActions>
      </form>
    </Modal>
  )
}
