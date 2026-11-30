import { Spinner } from './ui/Spinner'

export function FullPageSpinner({ label = 'Loading…' }: { label?: string }) {
  return (
    <div className="flex min-h-screen items-center justify-center bg-canvas" role="status" aria-live="polite">
      <div className="flex items-center gap-3 text-sm text-fg-muted">
        <Spinner className="h-5 w-5 text-primary" />
        <span>{label}</span>
      </div>
    </div>
  )
}
