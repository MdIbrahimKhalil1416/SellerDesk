import type { Page } from './api'

export interface AuditLogEntry {
  id: string
  action: string
  targetType: string
  targetId: string | null
  actorId: string
  actorName: string
  actorRole: string | null
  summary: string | null
  details: Record<string, string>
  createdAt: string
}

export interface AuditActionOption {
  action: string
  label: string
}

export interface AuditLogListParams {
  from?: string
  to?: string
  action?: string
  actorId?: string
  targetType?: string
  targetId?: string
  page?: number
  size?: number
}

export type AuditLogPage = Page<AuditLogEntry>
