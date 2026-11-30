import { CheckIcon, DotIcon } from '../../components/icons'
import { cn } from '../../lib/cn'
import { passwordRuleChecks } from './passwordPolicy'

/** Live checklist under a password input. Met rules turn green with a check; the text says it too. */
export function PasswordRules({ password }: { password: string }) {
  return (
    <ul className="mt-2 grid gap-1 text-xs sm:grid-cols-3" aria-label="Password rules">
      {passwordRuleChecks(password).map((rule) => (
        <li key={rule.label} className={cn('flex items-center gap-1.5', rule.ok ? 'text-success' : 'text-fg-subtle')}>
          {rule.ok ? <CheckIcon size={14} strokeWidth={2.25} /> : <DotIcon size={8} strokeWidth={2.5} />}
          {rule.label}
          <span className="sr-only">{rule.ok ? '(met)' : '(not met)'}</span>
        </li>
      ))}
    </ul>
  )
}
