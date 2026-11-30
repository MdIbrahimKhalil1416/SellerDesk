/** "Rahim Khan" → "RK". */
export function initialsOf(name: string | null | undefined): string {
  return (name ?? '?')
    .trim()
    .split(/\s+/)
    .map((part) => part[0] ?? '')
    .join('')
    .slice(0, 2)
    .toUpperCase()
}
