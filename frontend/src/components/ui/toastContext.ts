import { createContext, useContext } from 'react'

export type ToastTone = 'success' | 'error' | 'info'

export interface ToastApi {
  /** A short confirmation of a quick action ("Expense archived"). Errors of forms stay inline. */
  show: (message: string, tone?: ToastTone) => void
}

export const ToastContext = createContext<ToastApi | null>(null)

const NOOP: ToastApi = { show: () => {} }

/** `const toast = useToast(); toast.show('Saved')`. Outside the provider it does nothing. */
export function useToast(): ToastApi {
  return useContext(ToastContext) ?? NOOP
}
