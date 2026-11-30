import { useEffect, useId, useRef, type ReactNode } from 'react'
import { cn } from '../../lib/cn'
import { CloseIcon } from '../icons'

interface ModalProps {
  open: boolean
  title: string
  /** Grey line under the title. */
  description?: ReactNode
  children: ReactNode
  /** Escape, the backdrop and the X close the modal; ignored while `busy` (e.g. saving). */
  onClose: () => void
  busy?: boolean
  /** sm 400px · md 480px (default) · lg 640px. */
  size?: 'sm' | 'md' | 'lg'
}

const widths = { sm: 'sm:max-w-sm', md: 'sm:max-w-md', lg: 'sm:max-w-xl' }

/**
 * The dialog of the app (bottom sheet on phones). Focus moves into it when it opens and goes back
 * to where it was when it closes. For simple yes/no questions use ConfirmDialog.
 */
export function Modal({ open, title, description, children, onClose, busy, size = 'md' }: ModalProps) {
  const titleId = useId()
  const panelRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) return
    const previous = document.activeElement as HTMLElement | null
    // The first field, else the panel itself (so Tab starts inside the dialog).
    const first = panelRef.current?.querySelector<HTMLElement>('input, select, textarea, [data-autofocus]')
    ;(first ?? panelRef.current)?.focus()
    return () => previous?.focus?.()
  }, [open])

  useEffect(() => {
    if (!open) return
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && !busy && onClose()
    document.addEventListener('keydown', onKey)
    return () => document.removeEventListener('keydown', onKey)
  }, [open, busy, onClose])

  if (!open) return null
  return (
    <div className="fixed inset-0 z-50 flex items-end justify-center sm:items-center sm:p-4">
      <div className="absolute inset-0 animate-fade-in bg-backdrop" onClick={() => !busy && onClose()} />
      <div
        ref={panelRef}
        tabIndex={-1}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        className={cn(
          'relative max-h-[90vh] w-full animate-pop-in overflow-y-auto rounded-t-lg border border-border bg-surface p-5 shadow-overlay outline-none sm:rounded-lg',
          widths[size],
        )}
      >
        <div className="mb-4 flex items-start justify-between gap-3">
          <div className="min-w-0">
            <h2 id={titleId} className="text-[15px] font-semibold text-fg">
              {title}
            </h2>
            {description && <p className="mt-1 text-sm text-fg-muted">{description}</p>}
          </div>
          <button
            type="button"
            onClick={onClose}
            disabled={busy}
            className="-m-1 rounded-md p-1.5 text-fg-subtle transition-colors duration-150 ease-out hover:bg-surface-sunken hover:text-fg disabled:opacity-50"
            aria-label="Close"
          >
            <CloseIcon />
          </button>
        </div>
        {children}
      </div>
    </div>
  )
}

/** The button row at the bottom of a dialog: secondary left, primary right; stacked on phones. */
export function DialogActions({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cn('mt-5 flex flex-col-reverse gap-2 sm:flex-row sm:justify-end', className)}>{children}</div>
}
