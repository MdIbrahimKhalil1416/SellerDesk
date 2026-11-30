/**
 * Handing a downloaded PDF to the user. The file is already in memory (a Blob); these helpers
 * only decide whether it is saved or shown in a tab for printing.
 */

/** How long a shown PDF's object URL lives: long enough for the viewer to load it. */
const URL_LIFETIME_MS = 60_000

/** Saves the Blob as a file (the browser's normal download). */
export function saveBlob(blob: Blob, fileName: string): void {
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = fileName
  document.body.appendChild(link)
  link.click()
  link.remove()
  setTimeout(() => URL.revokeObjectURL(url), URL_LIFETIME_MS)
}

/**
 * Opens an empty tab right away, while the click still counts as a user action (a tab opened later,
 * after the request, would be stopped by popup blockers). Returns null if the browser blocked it.
 */
export function openPendingTab(message: string): Window | null {
  const tab = window.open('', '_blank')
  if (tab) {
    tab.document.title = message
    tab.document.body.textContent = message
  }
  return tab
}

/**
 * Shows the PDF in the tab from {@link openPendingTab}, where the browser's PDF viewer can print it.
 * Without a tab (popup blocked, or it was closed) the file is saved instead.
 */
export function showPdf(tab: Window | null, blob: Blob, fileName: string): void {
  if (!tab || tab.closed) {
    saveBlob(blob, fileName)
    return
  }
  const url = URL.createObjectURL(new Blob([blob], { type: 'application/pdf' }))
  tab.location.href = url
  setTimeout(() => URL.revokeObjectURL(url), URL_LIFETIME_MS)
}
