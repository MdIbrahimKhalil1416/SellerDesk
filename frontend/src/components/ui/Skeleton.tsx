import type { ReactNode } from 'react'
import { cn } from '../../lib/cn'

/** A grey placeholder block. Decorative: wrap groups in `SkeletonGroup` (role="status") with a label. */
export function Skeleton({ className }: { className?: string }) {
  return <div aria-hidden="true" className={cn('animate-skeleton rounded bg-surface-sunken', className)} />
}

export function SkeletonGroup({ label, className, children }: { label: string; className?: string; children: ReactNode }) {
  return (
    <div role="status" aria-label={label} className={className}>
      {children}
    </div>
  )
}

/** Placeholder for a list or table while its first page loads. */
export function ListSkeleton({ label = 'Loading', rows = 6 }: { label?: string; rows?: number }) {
  return (
    <SkeletonGroup label={label} className="overflow-hidden rounded-lg border border-border bg-surface">
      <div className="border-b border-border bg-surface-muted px-4 py-2.5">
        <Skeleton className="h-3 w-1/3" />
      </div>
      <div className="divide-y divide-border">
        {Array.from({ length: rows }, (_, i) => (
          <div key={i} className="flex items-center gap-4 px-4 py-3">
            <Skeleton className="h-3.5 w-24" />
            <Skeleton className="h-3.5 flex-1" />
            <Skeleton className="hidden h-3.5 w-20 sm:block" />
            <Skeleton className="h-3.5 w-16" />
          </div>
        ))}
      </div>
    </SkeletonGroup>
  )
}

/** Placeholder for a detail page: header line and two cards. */
export function DetailSkeleton({ label = 'Loading' }: { label?: string }) {
  return (
    <SkeletonGroup label={label} className="space-y-4">
      <Skeleton className="h-6 w-56" />
      <div className="grid gap-4 lg:grid-cols-3">
        <div className="space-y-3 rounded-lg border border-border bg-surface p-5 lg:col-span-2">
          <Skeleton className="h-4 w-1/3" />
          <Skeleton className="h-3.5 w-full" />
          <Skeleton className="h-3.5 w-5/6" />
          <Skeleton className="h-3.5 w-2/3" />
        </div>
        <div className="space-y-3 rounded-lg border border-border bg-surface p-5">
          <Skeleton className="h-4 w-1/2" />
          <Skeleton className="h-3.5 w-full" />
          <Skeleton className="h-3.5 w-3/4" />
        </div>
      </div>
    </SkeletonGroup>
  )
}

/** Placeholder for a row of stat cards. */
export function StatSkeleton({ count = 4, label = 'Loading numbers' }: { count?: number; label?: string }) {
  return (
    <SkeletonGroup label={label} className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
      {Array.from({ length: count }, (_, i) => (
        <div key={i} className="space-y-2.5 rounded-lg border border-border bg-surface p-4">
          <Skeleton className="h-3 w-20" />
          <Skeleton className="h-6 w-28" />
          <Skeleton className="h-3 w-32" />
        </div>
      ))}
    </SkeletonGroup>
  )
}
