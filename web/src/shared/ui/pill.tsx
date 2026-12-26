import type { HTMLAttributes } from 'react'
import { cn } from '@/shared/lib/cn'

export type PillTone = 'default' | 'primary' | 'success' | 'warning' | 'danger' | 'aurora'

const TONE_MAP: Record<PillTone, string> = {
  default: 'border-[var(--line-strong)] bg-[var(--bg-input)] text-secondary-foreground',
  primary: 'border-[rgba(var(--accent-rgb),0.45)] bg-[var(--color-primary-soft)] text-primary',
  success: 'border-success/40 bg-[var(--color-success-soft)] text-success',
  warning: 'border-warning/45 bg-[var(--color-warning-soft)] text-warning',
  danger: 'border-danger/45 bg-[var(--color-danger-soft)] text-danger',
  aurora: 'border-[var(--accent)] bg-[var(--accent)] text-[var(--accent-fg)] font-bold',
}

export function Pill({
  tone = 'default',
  className,
  ...rest
}: HTMLAttributes<HTMLSpanElement> & { tone?: PillTone }) {
  return (
    <span
      className={cn(
        'inline-flex items-center gap-1 rounded-[2px] border px-2 py-0.5 font-mono text-[11px] font-semibold tracking-tight',
        TONE_MAP[tone],
        className,
      )}
      {...rest}
    />
  )
}
