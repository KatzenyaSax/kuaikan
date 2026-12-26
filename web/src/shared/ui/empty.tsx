import type { ReactNode } from 'react'
import { cn } from '@/shared/lib/cn'

export function Empty({ title, description, action, className, testId }: {
  title: string
  description?: string | undefined
  icon?: ReactNode
  action?: ReactNode
  className?: string
  testId?: string | undefined
}) {
  return (
    <div data-testid={testId} className={cn('empty-notice', className)}>
      <p className="font-display text-lg font-bold">{title}</p>
      {description && <p className="mt-2 text-sm text-secondary-foreground">{description}</p>}
      {action && <div className="mt-4">{action}</div>}
    </div>
  )
}
