import { Card, CardBody, CardHeader, DescriptionList } from '../../components/ui/Card'
import { PageHeader } from '../../components/ui/PageHeader'
import { StatusPill } from '../../components/ui/StatusPill'
import { useAuth } from '../auth/authContext'

const UPCOMING = [
  { title: 'Orders', text: 'Track every order from pending to delivered.' },
  { title: 'Products & stock', text: 'Variants, stock levels and low-stock alerts.' },
  { title: 'Customers', text: 'Phone-based customer list with order history.' },
]

export function DashboardPage() {
  const { user, shop } = useAuth()

  return (
    <div className="space-y-5">
      <PageHeader
        title={`Welcome back, ${user?.name ?? ''}`}
        description={
          shop ? (
            <>
              You are managing <span className="font-medium text-fg">{shop.name}</span>.
            </>
          ) : (
            'Your account has no shop.'
          )
        }
        className="mb-0"
      />

      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {UPCOMING.map((card) => (
          <Card key={card.title}>
            <CardHeader title={card.title} actions={<StatusPill>Coming soon</StatusPill>} />
            <CardBody className="pt-1 text-[13px] text-fg-muted">{card.text}</CardBody>
          </Card>
        ))}
      </div>

      <Card>
        <CardHeader title="Your account" divider />
        <CardBody>
          <DescriptionList
            items={[
              { label: 'Email', value: <span className="break-all">{user?.email}</span> },
              { label: 'Role', value: user?.role },
              { label: 'Shop status', value: shop?.status ?? '-' },
            ]}
          />
        </CardBody>
      </Card>
    </div>
  )
}
