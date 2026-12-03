import type { AuditActionOption, AuditLogListParams, AuditLogPage } from '../types/audit'
import { api } from './client'

const BASE = '/api/v1/audit-logs'

export const auditApi = {
  async list(params: AuditLogListParams): Promise<AuditLogPage> {
    const { data } = await api.get<AuditLogPage>(BASE, {
      params: Object.fromEntries(Object.entries(params).filter(([, v]) => v !== undefined && v !== '')),
    })
    return data
  },

  async actions(): Promise<AuditActionOption[]> {
    const { data } = await api.get<AuditActionOption[]>(`${BASE}/actions`)
    return data
  },
}
