import type { HTMLAttributes } from 'react'
import { cn } from '@/shared/lib/cn'

export type CardProps = HTMLAttributes<HTMLDivElement> & {
  /** 是否开启交互悬停反馈（纯 CSS 边框与材质步进，零 JS 监听） */
  spotlight?: boolean
  /** 强对比表面层级 */
  strong?: boolean
  /** 内边距档位 */
  padding?: 'none' | 'sm' | 'md' | 'lg'
}

export function Card({
  className,
  spotlight = false,
  strong = false,
  padding = 'md',
  children,
  ...rest
}: CardProps) {
  const padClass =
    padding === 'none'
      ? ''
      : padding === 'sm'
        ? 'py-3'
        : padding === 'lg'
          ? 'py-5'
          : 'py-4'

  return (
    <div
      className={cn(
        'min-w-0',
        strong ? 'mono-panel-strong' : 'mono-card',
        spotlight && 'mono-card-interactive',
        padClass,
        className,
      )}
      {...rest}
    >
      {children}
    </div>
  )
}

export function CardHeader({ className, ...rest }: HTMLAttributes<HTMLDivElement>) {
  return <div className={cn('mb-3 flex items-start justify-between gap-3', className)} {...rest} />
}

export function CardTitle({ className, ...rest }: HTMLAttributes<HTMLHeadingElement>) {
  return (
    <h3
      className={cn(
        'font-display text-sm font-bold tracking-tight text-foreground uppercase',
        className,
      )}
      {...rest}
    />
  )
}

export function CardDescription({ className, ...rest }: HTMLAttributes<HTMLParagraphElement>) {
  return <p className={cn('text-xs leading-relaxed text-muted-foreground', className)} {...rest} />
}

export function CardContent({ className, ...rest }: HTMLAttributes<HTMLDivElement>) {
  return <div className={cn('space-y-3', className)} {...rest} />
}
