import { useEffect, useId, useRef, useState, type KeyboardEvent, type ReactNode } from 'react'
import { cn } from '../../lib/cn'

export interface MenuItem {
  label: ReactNode
  icon?: ReactNode
  onSelect: () => void
  /** Red text, for destructive actions. */
  danger?: boolean
  disabled?: boolean
}

/**
 * A button that opens a menu of actions (`role="menu"`). Keyboard: Enter/Space/ArrowDown open it and
 * focus the first item, arrows move, Home/End jump, Escape or Tab closes and returns focus to the
 * button. Clicking outside closes it.
 *
 * @param trigger the button's content; `triggerLabel` is its accessible name when the content is an icon
 */
export function Dropdown({
  trigger,
  triggerLabel,
  triggerClassName,
  header,
  items,
  align = 'end',
}: {
  trigger: ReactNode
  triggerLabel?: string
  triggerClassName?: string
  /** Non-interactive content at the top of the menu (e.g. the signed-in user). */
  header?: ReactNode
  items: MenuItem[]
  align?: 'start' | 'end'
}) {
  const [open, setOpen] = useState(false)
  const menuId = useId()
  const buttonRef = useRef<HTMLButtonElement>(null)
  const rootRef = useRef<HTMLDivElement>(null)
  const itemRefs = useRef<Array<HTMLButtonElement | null>>([])

  useEffect(() => {
    if (!open) return
    const onPointer = (e: PointerEvent) => {
      if (!rootRef.current?.contains(e.target as Node)) setOpen(false)
    }
    document.addEventListener('pointerdown', onPointer)
    return () => document.removeEventListener('pointerdown', onPointer)
  }, [open])

  function focusItem(index: number) {
    const enabled = items.map((it, i) => (it.disabled ? -1 : i)).filter((i) => i >= 0)
    if (enabled.length === 0) return
    const target = enabled[((index % enabled.length) + enabled.length) % enabled.length]
    if (target !== undefined) itemRefs.current[target]?.focus()
  }

  function openAndFocus() {
    setOpen(true)
    requestAnimationFrame(() => focusItem(0))
  }

  function close(returnFocus = true) {
    setOpen(false)
    if (returnFocus) buttonRef.current?.focus()
  }

  function onMenuKey(e: KeyboardEvent) {
    const current = itemRefs.current.findIndex((el) => el === document.activeElement)
    const enabled = items.map((it, i) => (it.disabled ? -1 : i)).filter((i) => i >= 0)
    const pos = enabled.indexOf(current)
    if (e.key === 'ArrowDown') {
      e.preventDefault()
      focusItem(pos + 1)
    } else if (e.key === 'ArrowUp') {
      e.preventDefault()
      focusItem(pos - 1)
    } else if (e.key === 'Home') {
      e.preventDefault()
      focusItem(0)
    } else if (e.key === 'End') {
      e.preventDefault()
      focusItem(enabled.length - 1)
    } else if (e.key === 'Escape') {
      e.preventDefault()
      close()
    } else if (e.key === 'Tab') {
      close(false)
    }
  }

  return (
    <div ref={rootRef} className="relative">
      <button
        ref={buttonRef}
        type="button"
        aria-haspopup="menu"
        aria-expanded={open}
        aria-controls={open ? menuId : undefined}
        aria-label={triggerLabel}
        onClick={() => (open ? close(false) : openAndFocus())}
        onKeyDown={(e) => {
          if (e.key === 'ArrowDown') {
            e.preventDefault()
            openAndFocus()
          }
        }}
        className={cn(
          'inline-flex items-center gap-2 rounded-md transition-colors duration-150 ease-out hover:bg-surface-sunken',
          open && 'bg-surface-sunken',
          triggerClassName,
        )}
      >
        {trigger}
      </button>
      {open && (
        <div
          id={menuId}
          role="menu"
          onKeyDown={onMenuKey}
          className={cn(
            'absolute top-full z-50 mt-1.5 min-w-52 animate-pop-in overflow-hidden rounded-lg border border-border bg-surface py-1 shadow-overlay',
            align === 'end' ? 'right-0' : 'left-0',
          )}
        >
          {header && <div className="border-b border-border px-3 pb-2 pt-1.5">{header}</div>}
          {items.map((item, i) => (
            <button
              key={i}
              ref={(el) => {
                itemRefs.current[i] = el
              }}
              type="button"
              role="menuitem"
              tabIndex={-1}
              disabled={item.disabled}
              onClick={() => {
                close()
                item.onSelect()
              }}
              className={cn(
                'flex w-full items-center gap-2.5 px-3 py-2 text-left text-sm transition-colors duration-150 ease-out',
                'hover:bg-surface-muted focus-visible:bg-surface-muted focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-focus disabled:cursor-not-allowed disabled:opacity-50',
                item.danger ? 'text-danger' : 'text-fg',
              )}
            >
              {item.icon && <span className={item.danger ? 'text-danger' : 'text-fg-subtle'}>{item.icon}</span>}
              {item.label}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
