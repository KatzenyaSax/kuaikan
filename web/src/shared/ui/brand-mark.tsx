import type { ReactNode } from 'react'
import { cn } from '@/shared/lib/cn'

/**
 * KUAIKAN 几何先锋徽标：锐利建筑切割 K 字 + 右上角信号校准点。
 */
export function BrandMark({ size = 32, className }: { size?: number; className?: string }) {
  return (
    <span
      className={cn(
        'relative inline-flex shrink-0 items-center justify-center border border-[var(--line-strong)] bg-[var(--accent)]',
        className,
      )}
      style={{ width: size, height: size }}
    >
      <svg
        width={Math.round(size * 0.72)}
        height={Math.round(size * 0.72)}
        viewBox="0 0 24 24"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
        aria-hidden="true"
      >
        <path
          d="M4 3H8.2V10.7L15.6 3H20.8L12.3 11.7L21 21H15.8L9.6 14.3L8.2 15.7V21H4V3Z"
          fill="var(--accent-fg)"
        />
      </svg>
      <span
        aria-hidden="true"
        className="absolute top-0.5 right-0.5 h-1.5 w-1.5"
        style={{ backgroundColor: 'var(--accent-fg)' }}
      />
    </span>
  )
}

/**
 * 精密图标框（替代过时发光渐变方块）：锐利边框 + 信号色标。
 */
export function LuminousIcon({
  children,
  gradient,
  size = 'md',
  className,
}: {
  children: ReactNode
  gradient?: string | undefined
  size?: 'sm' | 'md' | 'lg'
  className?: string
}) {
  const dims =
    size === 'sm'
      ? 'h-7 w-7'
      : size === 'lg'
        ? 'h-10 w-10'
        : 'h-8 w-8'

  return (
    <span
      className={cn(
        'inline-flex shrink-0 items-center justify-center border border-[var(--line-strong)] bg-[var(--bg-surface-strong)] text-primary',
        dims,
        className,
      )}
      style={gradient ? { borderTopWidth: 2, borderTopColor: gradient } : undefined}
    >
      {children}
    </span>
  )
}
