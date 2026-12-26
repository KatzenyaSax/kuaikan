import { cn } from '@/shared/lib/cn'

export type SegmentedOption<T extends string> = {
  value: T
  label: string
  badge?: number | string | undefined
  testId?: string | undefined
}

export function Segmented<T extends string>({ value, options, onChange, className, size = 'md' }: {
  value: T
  options: readonly SegmentedOption<T>[]
  onChange: (next: T) => void
  className?: string
  size?: 'sm' | 'md'
}) {
  return (
    <div role="tablist" className={cn('text-tabs', size === 'sm' && 'compact', className)}>
      {options.map((o) => (
        <button key={o.value} type="button" role="tab" aria-selected={o.value === value}
          data-testid={o.testId} onClick={() => onChange(o.value)}>
          {o.label}{Number(o.badge) > 0 && <span> {o.badge}</span>}
        </button>
      ))}
    </div>
  )
}
