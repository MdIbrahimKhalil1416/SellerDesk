import type { CourierCode, EventSource, ShipmentStatus } from '../../types/shipment'
import type { PillTone } from '../../components/ui/StatusPill'

export const SHIPMENT_STATUS_LABELS: Record<ShipmentStatus, string> = {
  BOOKING: 'Booking…',
  CREATED: 'Booked',
  PICKED_UP: 'Picked up',
  IN_TRANSIT: 'In transit',
  DELIVERED: 'Delivered',
  RETURNED: 'Returned',
  CANCELLED: 'Cancelled',
  FAILED: 'Booking failed',
}

/** On the way to the customer first, then the dead ends; for the status tabs. */
export const SHIPMENT_STATUSES: ShipmentStatus[] = ['BOOKING', 'CREATED', 'PICKED_UP', 'IN_TRANSIT', 'DELIVERED', 'RETURNED', 'CANCELLED', 'FAILED']

/** Tone in the shared StatusPill: waiting (warning), moving (info), delivered (success), back or failed (danger). */
export const SHIPMENT_STATUS_TONES: Record<ShipmentStatus, PillTone> = {
  BOOKING: 'warning',
  CREATED: 'info',
  PICKED_UP: 'info',
  IN_TRANSIT: 'info',
  DELIVERED: 'success',
  RETURNED: 'danger',
  CANCELLED: 'neutral',
  FAILED: 'danger',
}

/**
 * Mirrors ShipmentStatus.active() in the backend: at most one active shipment per order. While
 * one is active the order cannot be shipped or cancelled by hand (409 SHIPMENT_ACTIVE).
 */
export function isActiveShipment(status: ShipmentStatus): boolean {
  return status === 'BOOKING' || status === 'CREATED' || status === 'PICKED_UP' || status === 'IN_TRANSIT'
}

/** Mirrors CourierCode.displayName(). A real courier is added here with its backend provider. */
export const COURIER_LABELS: Record<CourierCode, string> = {
  MOCK: 'Mock courier',
}

export const COURIER_OPTIONS = (Object.keys(COURIER_LABELS) as CourierCode[]).map((value) => ({ value, label: COURIER_LABELS[value] }))

export const EVENT_SOURCE_LABELS: Record<EventSource, string> = {
  USER: 'Staff',
  SYSTEM: 'SellerDesk',
  WEBHOOK: 'Courier',
  POLL: 'Tracking',
}

/** Backend limits (SendShipmentRequest.note, CancelShipmentRequest.reason, bulk size). */
export const MAX_NOTE = 200
export const MAX_REASON = 500
export const BULK_BATCH_SIZE = 20
