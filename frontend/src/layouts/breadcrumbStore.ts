import { useEffect } from 'react'

// The current page's own label for its last crumb (e.g. "SD-1042"), set with useBreadcrumb().
let pageLabel: string | null = null
const listeners = new Set<() => void>()
function setPageLabel(label: string | null) {
  pageLabel = label
  listeners.forEach((l) => l())
}
export function subscribe(l: () => void) {
  listeners.add(l)
  return () => listeners.delete(l)
}

/** A detail page names itself in the breadcrumbs: `useBreadcrumb(order?.orderNumber)`. */
export function useBreadcrumb(label: string | null | undefined) {
  useEffect(() => {
    setPageLabel(label ?? null)
    return () => setPageLabel(null)
  }, [label])
}

export function currentPageLabel() {
  return pageLabel
}
