import type { ButtonHTMLAttributes } from 'react'
import { forwardRef } from 'react'
import { cn } from '@/shared/lib/cn'

export type ButtonVariant = 'primary' | 'secondary' | 'outline' | 'ghost' | 'danger'
export type ButtonSize = 'sm' | 'md' | 'lg'

export type ButtonProps = ButtonHTMLAttributes<HTMLButtonElement> & {
  variant?: ButtonVariant
  size?: ButtonSize
}

const VARIANT_CLASSES: Record<ButtonVariant, string> = {
  primary: 'btn-signal',
  secondary:
    'border border-[var(--line-strong)] bg-[var(--bg-surface)] text-foreground hover:border-[var(--accent)] hover:bg-[var(--bg-surface-hover)] font-semibold',
  outline:
    'border border-[var(--line-strong)] bg-transparent text-foreground hover:border-[var(--accent)] hover:bg-[var(--bg-surface-hover)] font-semibold',
  ghost:
    'border border-transparent bg-transparent text-secondary-foreground hover:bg-[var(--bg-surface-hover)] hover:text-foreground font-medium',
  danger:
    'border border-danger/55 bg-[var(--color-danger-soft)] text-danger hover:bg-danger hover:text-white font-semibold',
}

const SIZE_CLASSES: Record<ButtonSize, string> = {
  sm: 'h-8 px-3 text-xs gap-1.5',
  md: 'h-9 px-4 text-xs sm:text-sm gap-2',
  lg: 'h-11 px-5 text-sm gap-2',
}

export const Button = forwardRef<HTMLButtonElement, ButtonProps>(function Button(
  { variant = 'primary', size = 'md', className, type = 'button', disabled, ...rest },
  ref,
) {
  return (
    <button
      ref={ref}
      type={type}
      disabled={disabled}
      className={cn(
        'inline-flex cursor-pointer items-center justify-center rounded-[2px] whitespace-nowrap select-none transition-colors duration-150 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--ring-glow)] disabled:pointer-events-none disabled:opacity-40',
        VARIANT_CLASSES[variant],
        SIZE_CLASSES[size],
        className,
      )}
      {...rest}
    />
  )
})
