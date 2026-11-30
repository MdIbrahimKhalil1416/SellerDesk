import { useState, type FormEvent } from 'react'
import { useNavigate } from 'react-router'
import { ImageIcon } from '../../components/icons'
import { Alert } from '../../components/ui/Alert'
import { Button } from '../../components/ui/Button'
import { usePermissions } from '../auth/usePermissions'
import { ProductFields } from './components/ProductFields'
import { VariantsSection } from './components/VariantsSection'
import { splitCreateErrors, validateProductFields, type ProductFieldErrors, type ProductFieldsValue } from './productForm'
import { productErrorMessage } from './productErrors'
import { useCreateProduct } from './queries'
import { emptyRow, toVariantRequest, validateRows, type RowErrors, type VariantRow } from './variantRows'
import { PageHeader } from '../../components/ui/PageHeader'

/**
 * /products/new. Everything is sent in ONE request when saving; prices are converted from taka
 * to poisha only then. Photos are added on the product page right after (they need its id).
 */
export function ProductCreatePage() {
  const navigate = useNavigate()
  const { can } = usePermissions()
  const create = useCreateProduct()
  const [fields, setFields] = useState<ProductFieldsValue>({ name: '', description: '', category: '' })
  const [fieldErrors, setFieldErrors] = useState<ProductFieldErrors>({})
  const [rows, setRows] = useState<VariantRow[]>(() => [emptyRow()])
  const [rowErrors, setRowErrors] = useState<Record<string, RowErrors>>({})
  const [error, setError] = useState<string | null>(null)

  function onSubmit(event: FormEvent) {
    event.preventDefault()
    setError(null)
    const fErrors = validateProductFields(fields)
    const rErrors = validateRows(rows)
    setFieldErrors(fErrors)
    setRowErrors(rErrors)
    if (rows.length === 0) return setError('Add at least one variant.')
    if (Object.keys(fErrors).length > 0 || Object.keys(rErrors).length > 0) {
      return setError('Please fix the highlighted fields.')
    }

    create.mutate(
      {
        name: fields.name.trim(),
        description: fields.description.trim() || undefined,
        category: fields.category.trim() || undefined,
        variants: rows.map(toVariantRequest),
      },
      {
        onSuccess: (product) =>
          navigate(`/products/${product.id}`, { replace: true, state: { notice: 'Product created. You can add photos now.' } }),
        onError: (e) => {
          const mapped = splitCreateErrors(e, rows.map((r) => r.key))
          setFieldErrors(mapped.fields)
          setRowErrors(mapped.rows)
          // e.g. SKU_ALREADY_EXISTS: the clashing rows are marked, the alert says what to do.
          setError(productErrorMessage(e, 'Could not save the product.'))
        },
      },
    )
  }

  return (
    <form onSubmit={onSubmit} noValidate className="mx-auto max-w-6xl space-y-5 pb-24 sm:pb-0">
      <PageHeader back={{ to: '/products', label: 'Products' }} title="New product" className="mb-0" />

      {error && <Alert tone="error">{error}</Alert>}

      <section className="rounded-lg border border-border bg-surface p-4 sm:p-5">
        <h2 className="mb-4 font-semibold text-fg">Basic info</h2>
        <ProductFields value={fields} onChange={setFields} errors={fieldErrors} />
      </section>

      <section className="rounded-lg border border-border bg-surface p-4 sm:p-5">
        <h2 className="font-semibold text-fg">Variants</h2>
        <p className="mb-4 text-sm text-fg-muted">Prices in taka (৳). Stock starts at 0; add opening stock in Inventory later.</p>
        <VariantsSection
          rows={rows}
          onRowsChange={setRows}
          errors={rowErrors}
          readOnly={false}
          showCost={can('PRODUCT_EDIT')}
          showStock={false}
          productName={fields.name}
        />
      </section>

      <section className="flex items-center gap-3 rounded-lg border border-dashed border-border-strong bg-surface p-4 text-sm text-fg-muted">
        <ImageIcon />
        Photos can be added right after saving.
      </section>

      {/* Sticky on phones so the button is always reachable below a long variant list. */}
      <div className="fixed inset-x-0 bottom-0 z-20 border-t border-border bg-surface p-3 sm:static sm:border-0 sm:bg-transparent sm:p-0">
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={() => navigate('/products')} disabled={create.isPending}>
            Cancel
          </Button>
          <Button type="submit" loading={create.isPending}>
            {create.isPending ? 'Saving…' : 'Save product'}
          </Button>
        </div>
      </div>
    </form>
  )
}
