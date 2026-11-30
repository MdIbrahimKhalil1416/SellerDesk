import { useCallback, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { cn } from '../../lib/cn'
import { CloseIcon, ErrorIcon, InfoIcon, SuccessIcon } from '../icons'
import { ToastContext, type ToastTone } from './toastContext'

interface ToastItem {
  id: number
  tone: ToastTone
  message: string
}

const icons: Record<ToastTone, ReactNode> = { success: <SuccessIcon />, error: <ErrorIcon />, info: <InfoIcon /> }
const iconColors: Record<ToastTone, string> = { success: 'text-success', error: 'text-danger', info: 'text-primary' }
const DURATION = 4000

/**
 * Toasts in the bottom-right corner (bottom on phones), announced politely (`aria-live`). Each
 * disappears after 4 seconds, paused while hovered or focused; at most 3 at once.
 */
export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<ToastItem[]>([])
  const nextId = useRef(1)

  const dismiss = useCallback((id: number) => setToasts((all) => all.filter((t) => t.id !== id)), [])
  const show = useCallback((message: string, tone: ToastTone = 'success') => {
    const id = nextId.current++
    setToasts((all) => [...all.slice(-2), { id, tone, message }])
  }, [])
  const api = useMemo(() => ({ show }), [show])

  return (
    <ToastContext.Provider value={api}>
      {children}
      <div aria-live="polite" aria-atomic="false" className="pointer-events-none fixed inset-x-0 bottom-0 z-[60] flex flex-col items-center gap-2 p-4 sm:items-end">
        {toasts.map((t) => (
          <Toast key={t.id} toast={t} onDismiss={dismiss} />
        ))}
      </div>
    </ToastContext.Provider>
  )
}

function Toast({ toast, onDismiss }: { toast: ToastItem; onDismiss: (id: number) => void }) {
  const [paused, setPaused] = useState(false)
  useEffect(() => {
    if (paused) return
    const timer = window.setTimeout(() => onDismiss(toast.id), DURATION)
    return () => window.clearTimeout(timer)
  }, [paused, toast.id, onDismiss])

  return (
    <div
      role="status"
      onMouseEnter={() => setPaused(true)}
      onMouseLeave={() => setPaused(false)}
      onFocus={() => setPaused(true)}
      onBlur={() => setPaused(false)}
      className="pointer-events-auto flex w-full max-w-sm animate-pop-in items-start gap-2.5 rounded-lg border border-border bg-surface px-3.5 py-3 text-sm text-fg shadow-overlay"
    >
      <span className={cn('mt-0.5', iconColors[toast.tone])}>{icons[toast.tone]}</span>
      <p className="min-w-0 flex-1">{toast.message}</p>
      <button
        type="button"
        onClick={() => onDismiss(toast.id)}
        className="-m-1 rounded p-1 text-fg-subtle transition-colors duration-150 ease-out hover:bg-surface-sunken hover:text-fg"
        aria-label="Dismiss"
      >
        <CloseIcon size={14} />
      </button>
    </div>
  )
}

