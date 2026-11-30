import { ChevronLeftIcon, ChevronRightIcon } from '../icons'
import { Button } from './Button'
import { Spinner } from './Spinner'

/** Previous / "Page x of y" / Next. `page` is 0-based like the backend. Hidden when there is only one page. */
export function Pagination({ page, totalPages, loading, onPage }: { page: number; totalPages: number; loading: boolean; onPage: (page: number) => void }) {
  if (totalPages <= 1) return null
  return (
    <nav className="mt-3 flex items-center justify-between gap-3" aria-label="Pagination">
      <Button variant="secondary" size="sm" disabled={page === 0 || loading} onClick={() => onPage(page - 1)}>
        <ChevronLeftIcon /> Previous
      </Button>
      <span className="flex items-center gap-2 text-[13px] tabular-nums text-fg-muted" aria-live="polite">
        {loading && <Spinner className="h-3.5 w-3.5" />}
        Page {page + 1} of {totalPages}
      </span>
      <Button variant="secondary" size="sm" disabled={page + 1 >= totalPages || loading} onClick={() => onPage(page + 1)}>
        Next <ChevronRightIcon />
      </Button>
    </nav>
  )
}
