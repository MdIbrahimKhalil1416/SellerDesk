import { useState, type ReactNode } from 'react'
import { BoxIcon, DownloadIcon, EditIcon, OrdersIcon, PlusIcon, SearchIcon, TrashIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Avatar } from '../../components/ui/Avatar'
import { Button } from '../../components/ui/Button'
import { Card, CardBody, CardHeader, DescriptionList } from '../../components/ui/Card'
import { Checkbox } from '../../components/ui/Checkbox'
import { ConfirmDialog } from '../../components/ui/ConfirmDialog'
import { DateRangePicker } from '../../components/ui/DateRangePicker'
import { Drawer } from '../../components/ui/Drawer'
import { Dropdown } from '../../components/ui/Dropdown'
import { EmptyState, ErrorState } from '../../components/ui/EmptyState'
import { DialogActions, Modal } from '../../components/ui/Modal'
import { LiveIndicator } from '../../components/ui/LiveIndicator'
import { MoneyInput } from '../../components/ui/MoneyInput'
import { PageHeader } from '../../components/ui/PageHeader'
import { Pagination } from '../../components/ui/Pagination'
import { PasswordField } from '../../components/ui/PasswordField'
import { RiskBadge } from '../../components/ui/RiskBadge'
import { Select } from '../../components/ui/Select'
import { DetailSkeleton, ListSkeleton, StatSkeleton } from '../../components/ui/Skeleton'
import { Spinner } from '../../components/ui/Spinner'
import { StatCard, StatGrid } from '../../components/ui/StatCard'
import { StatusPill } from '../../components/ui/StatusPill'
import { Switch } from '../../components/ui/Switch'
import { CardList, CardListItem, ResponsiveTable, Table, TableContainer, TBody, Td, Th, THead, Tr } from '../../components/ui/Table'
import { Segmented, Tabs } from '../../components/ui/Tabs'
import { TextArea } from '../../components/ui/TextArea'
import { TextField } from '../../components/ui/TextField'
import { useToast } from '../../components/ui/toastContext'
import { presetRange, type Preset } from '../../lib/dateRange'

/**
 * /design — development builds only (docs/UI.md §6). Every shared component in every state, in the
 * light and the dark theme side by side. Not linked from the app; not part of production bundles.
 */
export function DesignPage() {
  return (
    <div>
      <PageHeader title="Design system" description="Shared components and tokens (docs/UI.md). Development builds only." />
      <div className="grid gap-6 2xl:grid-cols-2">
        <ThemePanel theme="light" />
        <ThemePanel theme="dark" />
      </div>
    </div>
  )
}

function ThemePanel({ theme }: { theme: 'light' | 'dark' }) {
  return (
    <div data-theme={theme} className="space-y-6 rounded-lg border border-border bg-canvas p-4 text-fg sm:p-6">
      <p className="text-xs font-semibold uppercase tracking-wider text-fg-subtle">{theme} theme</p>
      <Gallery />
    </div>
  )
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Card>
      <CardHeader title={title} divider />
      <CardBody className="space-y-4">{children}</CardBody>
    </Card>
  )
}

function Row({ children }: { children: ReactNode }) {
  return <div className="flex flex-wrap items-center gap-2">{children}</div>
}

const SWATCHES = [
  'canvas', 'surface', 'surface-muted', 'surface-sunken', 'border', 'border-strong', 'fg', 'fg-muted', 'fg-subtle',
  'primary', 'primary-solid', 'primary-soft', 'success', 'success-soft', 'warning', 'warning-soft', 'danger', 'danger-soft', 'sidebar', 'sidebar-active',
]

function Gallery() {
  const toast = useToast()
  const [tab, setTab] = useState<'all' | 'open' | 'done'>('all')
  const [seg, setSeg] = useState<'day' | 'week' | 'month'>('day')
  const [checked, setChecked] = useState(true)
  const [on, setOn] = useState(true)
  const [modal, setModal] = useState(false)
  const [confirm, setConfirm] = useState(false)
  const [drawer, setDrawer] = useState(false)
  const [page, setPage] = useState(1)
  const [preset, setPreset] = useState<Preset>('30d')
  const [range, setRange] = useState(presetRange('30d'))

  return (
    <>
      <Section title="Colors">
        <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
          {SWATCHES.map((name) => (
            <div key={name} className="flex items-center gap-2 text-xs">
              <span className="h-6 w-6 shrink-0 rounded border border-border" style={{ background: `var(--sd-${name})` }} />
              <span className="truncate font-mono text-fg-muted">{name}</span>
            </div>
          ))}
        </div>
      </Section>

      <Section title="Typography">
        <h1 className="text-xl font-semibold tracking-tight">Page title 20/28</h1>
        <h2 className="text-[15px] font-semibold">Section title 15/22</h2>
        <p className="text-sm">Body 14/20 — অর্ডার ডেলিভারি হয়েছে (Bangla in Noto Sans Bengali).</p>
        <p className="text-[13px] text-fg-muted">Secondary 13/18</p>
        <p className="text-xs text-fg-subtle">Caption 12/16</p>
        <p className="text-2xl font-semibold tabular-nums">৳1,23,456.78</p>
      </Section>

      <Section title="Buttons">
        <Row>
          <Button>Primary</Button>
          <Button variant="secondary">Secondary</Button>
          <Button variant="ghost">Ghost</Button>
          <Button variant="danger">Danger</Button>
        </Row>
        <Row>
          <Button size="sm">Small</Button>
          <Button size="md">Medium</Button>
          <Button size="lg">Large</Button>
          <Button>
            <PlusIcon /> With icon
          </Button>
          <Button variant="secondary" aria-label="Download">
            <DownloadIcon />
          </Button>
        </Row>
        <Row>
          <Button disabled>Disabled</Button>
          <Button variant="secondary" disabled>
            Disabled
          </Button>
          <Button loading>Saving</Button>
          <Button variant="secondary" loading>
            Loading
          </Button>
        </Row>
      </Section>

      <Section title="Form controls">
        <div className="grid gap-4 sm:grid-cols-2">
          <TextField label="Default" placeholder="Rahim Khan" />
          <TextField label="With hint" hint="Shown to the customer." defaultValue="SD" />
          <TextField label="Invalid" error="Enter a valid phone number" defaultValue="0171" />
          <TextField label="Disabled" disabled defaultValue="Can't change" />
          <TextField label="Read only" readOnly defaultValue="SD-1042" />
          <TextField label="Search" hideLabel placeholder="Search orders" leading={<SearchIcon />} />
          <MoneyInput label="Amount, ৳" defaultValue="1500" />
          <PasswordField label="Password" defaultValue="secret123" />
          <Select label="Category" options={[{ value: 'ADS', label: 'Ads' }, { value: 'RENT', label: 'Rent' }]} />
          <Select label="Invalid select" error="Choose one" options={[{ value: '', label: 'Choose…' }]} />
          <TextArea label="Note" rows={2} hint="Optional" />
          <TextArea label="Invalid note" rows={2} error="Too long" />
        </div>
        <div className="grid gap-3 sm:grid-cols-2">
          <Checkbox label="Checked" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
          <Checkbox label="Unchecked" defaultChecked={false} />
          <Checkbox label="Indeterminate" indeterminate readOnly />
          <Checkbox label="Disabled" disabled description="With a description" />
          <Switch label="Email notifications" description="Daily summary at 08:00" checked={on} onChange={setOn} />
          <Switch label="Disabled switch" checked={false} onChange={() => {}} disabled />
        </div>
      </Section>

      <Section title="Navigation">
        <Tabs
          label="Order status"
          value={tab}
          onChange={setTab}
          items={[
            { value: 'all', label: 'All', count: 128 },
            { value: 'open', label: 'Open', count: 12 },
            { value: 'done', label: 'Done' },
          ]}
        />
        <Row>
          <Segmented label="Granularity" value={seg} onChange={setSeg} items={[{ value: 'day', label: 'Day' }, { value: 'week', label: 'Week' }, { value: 'month', label: 'Month' }]} />
          <Dropdown
            triggerClassName="border border-border-strong/60 bg-surface px-3 h-9 text-sm font-medium"
            trigger="Actions"
            align="start"
            items={[
              { label: 'Edit', icon: <EditIcon />, onSelect: () => toast.show('Edit chosen', 'info') },
              { label: 'Disabled item', onSelect: () => {}, disabled: true },
              { label: 'Delete', icon: <TrashIcon />, danger: true, onSelect: () => toast.show('Deleted') },
            ]}
          />
        </Row>
        <DateRangePicker preset={preset} range={range} onPreset={(p) => { setPreset(p); setRange(presetRange(p)) }} onCustom={(r) => { setPreset('custom'); setRange(r) }} />
        <Pagination page={page} totalPages={5} loading={false} onPage={setPage} />
      </Section>

      <Section title="Status and feedback">
        <Row>
          <StatusPill>Pending</StatusPill>
          <StatusPill tone="info">Confirmed</StatusPill>
          <StatusPill tone="success">Delivered</StatusPill>
          <StatusPill tone="warning">Low stock</StatusPill>
          <StatusPill tone="danger">Cancelled</StatusPill>
          <RiskBadge level="LOW" score={10} />
          <RiskBadge level="MEDIUM" score={40} />
          <RiskBadge level="HIGH" score={75} />
          <Avatar name="Rahim Khan" />
          <Spinner className="text-primary" />
        </Row>
        <Row>
          <LiveIndicator state="online" showLabel />
          <LiveIndicator state="connecting" showLabel />
          <LiveIndicator state="offline" showLabel />
        </Row>
        <Alert tone="info">Numbers may be up to 2 minutes behind.</Alert>
        <Alert tone="success">Settings saved.</Alert>
        <Alert tone="warning" title="Some sales are not in this profit">2 delivered orders have no cost price.</Alert>
        <Alert tone="error">Cannot reach the server. Check your internet connection.</Alert>
        <Row>
          <Button variant="secondary" onClick={() => toast.show('Expense archived')}>Success toast</Button>
          <Button variant="secondary" onClick={() => toast.show('Could not print', 'error')}>Error toast</Button>
          <Button variant="secondary" onClick={() => toast.show('Link copied', 'info')}>Info toast</Button>
        </Row>
      </Section>

      <Section title="Data">
        <StatGrid>
          <StatCard label="Net profit" value="৳24,570" hint="After goods, courier, returns and expenses" />
          <StatCard label="Net loss" value="−৳10,560" tone="danger" hint="Linked hint" to="/design" />
          <StatCard label="Delivery rate" value="66.7%" hint="Delivered ÷ finished" />
          <StatCard label="Orders" value="128" />
        </StatGrid>
        <ResponsiveTable
          table={
            <TableContainer>
              <Table caption="Sample orders">
                <THead>
                  <tr>
                    <Th>Order</Th>
                    <Th>Customer</Th>
                    <Th>Status</Th>
                    <Th numeric>Total</Th>
                  </tr>
                </THead>
                <TBody>
                  <Tr>
                    <Td className="font-medium">SD-1042</Td>
                    <Td>Rahim Khan</Td>
                    <Td>
                      <StatusPill tone="success">Delivered</StatusPill>
                    </Td>
                    <Td numeric>৳1,250</Td>
                  </Tr>
                  <Tr selected>
                    <Td className="font-medium">SD-1043</Td>
                    <Td>করিম হোসেন</Td>
                    <Td>
                      <StatusPill tone="info">Confirmed</StatusPill>
                    </Td>
                    <Td numeric>৳860</Td>
                  </Tr>
                </TBody>
              </Table>
            </TableContainer>
          }
          cards={
            <CardList label="Sample orders">
              <CardListItem>
                <div className="flex justify-between">
                  <span className="font-medium">SD-1042</span>
                  <StatusPill tone="success">Delivered</StatusPill>
                </div>
                <p className="text-[13px] text-fg-muted">Rahim Khan · ৳1,250</p>
              </CardListItem>
            </CardList>
          }
        />
        <Card>
          <CardHeader title="Card with actions" description="Description line" actions={<Button size="sm" variant="secondary">Edit</Button>} divider />
          <CardBody>
            <DescriptionList items={[{ label: 'Phone', value: '01712345678' }, { label: 'District', value: 'Dhaka' }]} />
          </CardBody>
        </Card>
      </Section>

      <Section title="Empty, error and loading">
        <EmptyState icon={<OrdersIcon />} title="No orders yet" text="Orders you create appear here." action={<Button><PlusIcon /> New order</Button>} />
        <EmptyState compact icon={<BoxIcon />} title="No products match" text="Try another search." />
        <ErrorState message="Could not load orders." onRetry={() => toast.show('Retrying…', 'info')} />
        <StatSkeleton />
        <ListSkeleton rows={3} label="Loading sample list" />
        <DetailSkeleton label="Loading sample detail" />
      </Section>

      <Section title="Overlays">
        <Row>
          <Button variant="secondary" onClick={() => setModal(true)}>Open dialog</Button>
          <Button variant="secondary" onClick={() => setConfirm(true)}>Open confirm</Button>
          <Button variant="secondary" onClick={() => setDrawer(true)}>Open drawer</Button>
        </Row>
        <Modal open={modal} title="Add expense" description="The amount is in taka." onClose={() => setModal(false)}>
          <TextField label="Amount" />
          <DialogActions>
            <Button variant="secondary" onClick={() => setModal(false)}>Cancel</Button>
            <Button onClick={() => setModal(false)}>Save</Button>
          </DialogActions>
        </Modal>
        <ConfirmDialog open={confirm} title="Archive this expense?" confirmLabel="Archive" danger onConfirm={() => setConfirm(false)} onCancel={() => setConfirm(false)}>
          It stops counting in every total.
        </ConfirmDialog>
        <Drawer open={drawer} title="Edit variant" onClose={() => setDrawer(false)} footer={<Button onClick={() => setDrawer(false)}>Save</Button>}>
          <TextField label="SKU" defaultValue="TEE-M" />
        </Drawer>
      </Section>
    </>
  )
}
