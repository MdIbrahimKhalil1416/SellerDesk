import { api } from './client'

export interface RealtimeTicket {
  ticket: string
  expiresInSeconds: number
}

/** Live-updates ticket (docs/modules/REALTIME.md §3). Single use, 30 s. The shop comes from the token. */
export const realtimeApi = {
  async ticket(): Promise<RealtimeTicket> {
    const { data } = await api.post<RealtimeTicket>('/api/v1/realtime/ticket')
    return data
  },
}
