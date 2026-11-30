import { Alert } from '../../../components/ui/Alert'
import { Button } from '../../../components/ui/Button'
import type { DocumentType } from '../../../types/document'
import { documentErrorMessage, DOCUMENT_LABELS, useDownloadDocument } from '../orderDocuments'

const TYPES: DocumentType[] = ['INVOICE', 'PACKING_SLIP']

/**
 * "Download invoice" / "Download packing slip" on the order page. Anyone who can open the order
 * may download both (ORDER_VIEW). The PDF is built on the server from the order as it was agreed.
 */
export function OrderDocumentButtons({ orderId }: { orderId: string }) {
  const download = useDownloadDocument(orderId)

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap gap-2">
        {TYPES.map((type) => (
          <Button
            key={type}
            variant="secondary"
            loading={download.isPending && download.variables === type}
            disabled={download.isPending && download.variables !== type}
            onClick={() => download.mutate(type)}
          >
            Download {DOCUMENT_LABELS[type].one}
          </Button>
        ))}
      </div>
      {download.isError && (
        <Alert tone="error">
          {documentErrorMessage(download.error, `Could not create the ${DOCUMENT_LABELS[download.variables].one}.`)}
        </Alert>
      )}
    </div>
  )
}
