import type { TextareaHTMLAttributes } from 'react'
import { cn } from '../../lib/cn'
import { controlClasses } from './controlClasses'
import { FormField } from './FormField'

interface TextAreaProps extends TextareaHTMLAttributes<HTMLTextAreaElement> {
  label: string
  error?: string
  hint?: string
}

export function TextArea({ label, error, hint, className, id, required, ...rest }: TextAreaProps) {
  return (
    <FormField label={label} error={error} hint={hint} id={id} required={required} className={className}>
      {(field) => <textarea {...field} required={required} className={cn(controlClasses(!!error), 'py-2 leading-5')} {...rest} />}
    </FormField>
  )
}
