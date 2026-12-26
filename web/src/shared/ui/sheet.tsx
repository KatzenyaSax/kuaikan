import { useEffect } from 'react'
import type { ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { X } from 'lucide-react'
import { cn } from '@/shared/lib/cn'

export function Sheet({
  open,
  onClose,
  title,
  subtitle,
  headerAction,
  side = 'right',
  children,
  testId,
  className,
}: {
  open: boolean
  onClose: () => void
  title?: ReactNode
  subtitle?: ReactNode
  headerAction?: ReactNode
  side?: 'right' | 'left' | 'bottom'
  children: ReactNode
  testId?: string | undefined
  className?: string
}) {
  useEffect(() => {
    if (!open) return
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose()
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [open, onClose])

  if (!open) return null

  const animClass =
    side === 'right'
      ? 'animate-kk-slide-right'
      : side === 'left'
        ? 'animate-kk-slide-left'
        : 'animate-kk-slide-up'

  const positionClass =
    side === 'right'
      ? 'inset-y-0 right-0 h-full w-full max-w-[440px] border-l'
      : side === 'left'
        ? 'inset-y-0 left-0 h-full w-full max-w-[360px] border-r'
        : 'inset-x-0 bottom-0 max-h-[85vh] w-full border-t'

  const content = (
    <div className="fixed inset-0 z-50 flex" style={{ contain: 'layout style' }}>
      <div
        onClick={onClose}
        className="animate-kk-fade-in fixed inset-0 bg-black/65"
      />
      <div
        role="dialog"
        aria-modal="true"
        data-testid={testId}
        className={cn(
          'mono-panel-strong fixed z-10 flex flex-col overflow-hidden',
          positionClass,
          animClass,
          className,
        )}
      >
        {/* 顶部 2px 信号校准线 */}
        <div className="h-[2px] w-full shrink-0 bg-[var(--accent)]" />
        {(title || headerAction) && (
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--line)] bg-[var(--bg-surface)] px-4 py-3">
            <div className="min-w-0">
              {title && (
                <div className="font-display text-lg font-bold text-foreground">
                  {title}
                </div>
              )}
              {subtitle && (
                <div className="mt-0.5 font-mono text-[11px] text-muted-foreground">{subtitle}</div>
              )}
            </div>
            <div className="flex items-center gap-1.5">
              {headerAction}
              <button
                type="button"
                onClick={onClose}
                aria-label="关闭"
                className="inline-flex h-8 w-8 cursor-pointer items-center justify-center border border-[var(--line)] text-muted-foreground transition-colors hover:border-[var(--line-strong)] hover:bg-[var(--bg-surface-hover)] hover:text-foreground"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
          </div>
        )}
        <div className="flex-1 overflow-y-auto overscroll-contain px-5 py-4">{children}</div>
      </div>
    </div>
  )

  return typeof document !== 'undefined' ? createPortal(content, document.body) : content
}
