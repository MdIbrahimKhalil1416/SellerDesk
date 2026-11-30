import axios from 'axios'
import type { DocumentType } from '../types/document'
import { api } from './client'

/** A downloaded PDF and the file name the server suggests. */
export interface PdfFile {
  blob: Blob
  fileName: string
}

/** The server's limit for one bulk PDF (docs/API.md §7a). */
export const MAX_BULK_DOCUMENTS = 50

/** Bulk PDFs of 50 orders take a few seconds; the default 20 s would be tight on a waking server. */
const PDF_TIMEOUT = 60_000

/**
 * Invoice and packing slip PDFs (docs/API.md §7a). No shopId anywhere.
 *
 * The response is a Blob. An error response is a Blob too (JSON inside): it is turned back into
 * the parsed ApiError, so `getApiError` / `errorMessage` work as for every other call.
 */
export const documentsApi = {
  invoice(orderId: string): Promise<PdfFile> {
    return getPdf(`/api/v1/orders/${encodeURIComponent(orderId)}/invoice`)
  },

  packingSlip(orderId: string): Promise<PdfFile> {
    return getPdf(`/api/v1/orders/${encodeURIComponent(orderId)}/packing-slip`)
  },

  /** One PDF with a document per order, in this order. 1–50 unique ids. */
  async bulk(type: DocumentType, orderIds: string[]): Promise<PdfFile> {
    try {
      const response = await api.post<Blob>('/api/v1/orders/documents', { type, orderIds }, {
        responseType: 'blob',
        headers: { Accept: 'application/pdf, application/json' },
        timeout: PDF_TIMEOUT,
      })
      return { blob: response.data, fileName: fileNameOf(response.headers['content-disposition'], 'documents.pdf') }
    } catch (error) {
      throw await withJsonError(error)
    }
  },
}

async function getPdf(path: string): Promise<PdfFile> {
  try {
    const response = await api.get<Blob>(path, {
      params: { download: true },
      responseType: 'blob',
      headers: { Accept: 'application/pdf, application/json' },
      timeout: PDF_TIMEOUT,
    })
    return { blob: response.data, fileName: fileNameOf(response.headers['content-disposition'], 'document.pdf') }
  } catch (error) {
    throw await withJsonError(error)
  }
}

/** `attachment; filename="invoice-SD-1042.pdf"` → `invoice-SD-1042.pdf`. */
function fileNameOf(disposition: unknown, fallback: string): string {
  if (typeof disposition !== 'string') return fallback
  const match = /filename="?([^";]+)"?/i.exec(disposition)
  return match?.[1] ?? fallback
}

/** With `responseType: 'blob'` the JSON error body arrives as a Blob: parse it back. */
async function withJsonError(error: unknown): Promise<unknown> {
  if (axios.isAxiosError(error) && error.response?.data instanceof Blob) {
    try {
      error.response.data = JSON.parse(await error.response.data.text()) as unknown
    } catch {
      // Not JSON (a proxy's HTML page): leave it; errorMessage falls back to the HTTP status.
    }
  }
  return error
}
