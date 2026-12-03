import type { LimitType, Plan } from '../../types/subscription'

export function overLimitDescriptions(
  plan: Plan,
  limits: Record<LimitType, number>,
  usage: Record<LimitType, number>,
): string[] {
  const messages: string[] = []
  const productsLimit = limits.ACTIVE_PRODUCTS ?? -1
  const productsUsed = usage.ACTIVE_PRODUCTS ?? 0
  if (productsLimit >= 0 && productsUsed > productsLimit) {
    const excess = productsUsed - productsLimit
    messages.push(
      `You have ${productsUsed} products; ${plan} allows ${productsLimit}. Archive ${excess} or upgrade to add new products.`,
    )
  }

  const staffLimit = limits.STAFF_USERS ?? -1
  const staffUsed = usage.STAFF_USERS ?? 0
  if (staffLimit >= 0 && staffUsed > staffLimit) {
    messages.push(
      `You have ${staffUsed} active staff/invitations; ${plan} allows ${staffLimit}. Existing staff keep access, or upgrade to add more.`,
    )
  }

  const ordersLimit = limits.ORDERS_PER_MONTH ?? -1
  const ordersUsed = usage.ORDERS_PER_MONTH ?? 0
  if (ordersLimit >= 0 && ordersUsed >= ordersLimit) {
    messages.push(
      `You have used ${ordersUsed} of ${ordersLimit} orders allowed on ${plan} this month. Upgrade to create more orders.`,
    )
  }
  return messages
}
