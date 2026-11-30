import { cn } from '../../../lib/cn'
import { formatTaka } from '../../../lib/money'

/** Subtotal → COD. Shared with the live preview on the New Order form. */
export function MoneyLines({ subtotal, discount, deliveryCharge, total, advancePaid, codAmount }: {
  subtotal: number
  discount: number
  deliveryCharge: number
  total: number
  advancePaid: number
  codAmount: number
}) {
  const row = (label: string, value: string, strong?: boolean) => (
    <div className={cn('flex justify-between gap-3', strong && 'font-semibold text-fg')}>
      <dt className={strong ? undefined : 'text-fg-muted'}>{label}</dt>
      <dd className="tabular-nums">{value}</dd>
    </div>
  )
  return (
    <dl className="mt-3 space-y-1.5">
      {row('Subtotal', formatTaka(subtotal))}
      {discount > 0 && row('Discount', `− ${formatTaka(discount)}`)}
      {row('Delivery', formatTaka(deliveryCharge))}
      <div className="border-t border-border pt-1.5">{row('Total', formatTaka(total), true)}</div>
      {advancePaid > 0 && row('Advance paid', `− ${formatTaka(advancePaid)}`)}
      <div className="rounded-lg bg-primary-soft px-2 py-1.5 text-primary">{row('Cash on delivery', formatTaka(codAmount), true)}</div>
    </dl>
  )
}
