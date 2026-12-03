import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { auditApi } from '../../api/audit'
import type { AuditLogListParams } from '../../types/audit'

export const auditKeys = {
  all: ['audit-logs'] as const,
  list: (params: AuditLogListParams) => ['audit-logs', 'list', params] as const,
  actions: ['audit-logs', 'actions'] as const,
}

export function useAuditLogs(params: AuditLogListParams) {
  return useQuery({
    queryKey: auditKeys.list(params),
    queryFn: () => auditApi.list(params),
    placeholderData: keepPreviousData,
  })
}

export function useAuditActions() {
  return useQuery({
    queryKey: auditKeys.actions,
    queryFn: () => auditApi.actions(),
    staleTime: 10 * 60_000,
  })
}
