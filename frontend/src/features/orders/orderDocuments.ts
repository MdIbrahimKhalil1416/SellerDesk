import { useMutation } from '@tanstack/react-query'
import { documentsApi, MAX_BULK_DOCUMENTS } from '../../api/documents'
import { errorMessage, getApiError } from '../../lib/apiError'
import { openPendingTab, saveBlob, showPdf } from '../../lib/pdfFiles'
import type { DocumentType } from '../../types/document'

/** Invoice / packing slip downloads and bulk printing (docs/API.md §7a). */

export const DOCUMENT_LABELS: Record<DocumentType, { one: string; many: string }> = {
  INVOICE: { one: 'invoice', many: 'invoices' },
  PACKING_SLIP: { one: 'packing slip', many: 'packing slips' },
}

export { MAX_BULK_DOCUMENTS }

const DOCUMENT_ERROR_MESSAGES: Record<string, string> = {
  PDF_BUSY: 'Many documents are being printed right now. Try again in a moment.',
  NOT_FOUND: 'Some of these orders no longer exist. Reload the list and try again.',
  VALIDATION_FAILED: `Select between 1 and ${MAX_BULK_DOCUMENTS} different orders.`,
  FORBIDDEN: 'You do not have permission to print documents.',
}

export function documentErrorMessage(error: unknown, fallback: string): string {
  const apiError = getApiError(error)
  return (apiError && DOCUMENT_ERROR_MESSAGES[apiError.code]) || errorMessage(error, fallback)
}

/** Saves the invoice or packing slip of one order as a file. */
export function useDownloadDocument(orderId: string) {
  return useMutation({
    mutationFn: async (type: DocumentType) => {
      const file = type === 'INVOICE' ? await documentsApi.invoice(orderId) : await documentsApi.packingSlip(orderId)
      saveBlob(file.blob, file.fileName)
    },
  })
}

/**
 * One PDF for the selected orders, shown in a new tab for printing. The tab is opened by the
 * caller in the click handler (see `openPendingTab`); on an error it is closed again.
 */
export function usePrintDocuments() {
  return useMutation({
    mutationFn: async ({ type, orderIds, tab }: { type: DocumentType; orderIds: string[]; tab: Window | null }) => {
      try {
        const file = await documentsApi.bulk(type, orderIds)
        showPdf(tab, file.blob, file.fileName)
      } catch (error) {
        tab?.close()
        throw error
      }
    },
  })
}

export { openPendingTab }
