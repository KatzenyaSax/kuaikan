import { useEffect } from 'react'
import type { ReactNode } from 'react'
import { createPortal } from 'react-dom'
import { X } from 'lucide-react'
import { Button } from '@/shared/ui/button'
import { cn } from '@/shared/lib/cn'

export function Dialog({
  open,
  onClose,
  title,
  description,
  children,
  testId,
  className,
}: {
  open: boolean
  onClose: () => void
  title: ReactNode
  description?: ReactNode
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

  const content = (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4"
      style={{ contain: 'layout style' }}
    >
      <div onClick={onClose} className="animate-kk-fade-in fixed inset-0 bg-black/70" />
      <div
        role="dialog"
        aria-modal="true"
        data-testid={testId}
        className={cn(
          'mono-panel-strong animate-kk-scale-in relative z-10 w-full max-w-lg overflow-hidden rounded-[2px]',
          className,
        )}
      >
        <div className="h-[2px] w-full bg-[var(--accent)]" />
        <div className="flex items-start justify-between gap-3 border-b border-[var(--line)] bg-[var(--bg-surface)] px-5 py-4">
          <div>
            <h2 className="font-display text-base font-bold tracking-tight text-foreground">
              {title}
            </h2>
            {description && (
              <p className="mt-1 text-xs leading-relaxed text-muted-foreground">{description}</p>
            )}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="关闭弹窗"
            className="inline-flex h-8 w-8 cursor-pointer items-center justify-center border border-[var(--line)] text-muted-foreground transition-colors hover:border-[var(--line-strong)] hover:bg-[var(--bg-surface-hover)] hover:text-foreground"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        <div className="p-5">{children}</div>
      </div>
    </div>
  )

  return typeof document !== 'undefined' ? createPortal(content, document.body) : content
}

export function ConfirmDialog({
  open,
  onClose,
  onConfirm,
  title,
  description,
  confirmLabel = '确认',
  cancelLabel = '取消',
  danger = false,
  pending = false,
  error,
  testId,
  confirmTestId,
}: {
  open: boolean
  onClose: () => void
  onConfirm: () => void
  title: string
  description: ReactNode
  confirmLabel?: string
  cancelLabel?: string
  danger?: boolean
  pending?: boolean
  error?: string | null | undefined
  testId?: string | undefined
  confirmTestId?: string | undefined
}) {
  return (
    <Dialog open={open} onClose={onClose} title={title} testId={testId}>
      <div className="space-y-5">
        <div className="text-sm leading-relaxed text-secondary-foreground">{description}</div>
        {error && (
          <p className="border border-danger/45 bg-[var(--color-danger-soft)] px-3.5 py-2.5 text-xs font-medium text-danger">
            {error}
          </p>
        )}
        <div className="flex justify-end gap-2">
          <Button variant="secondary" onClick={onClose} disabled={pending}>
            {cancelLabel}
          </Button>
          <Button
            variant={danger ? 'danger' : 'primary'}
            onClick={onConfirm}
            disabled={pending}
            data-testid={confirmTestId}
          >
            {pending ? '处理中…' : confirmLabel}
          </Button>
        </div>
      </div>
    </Dialog>
  )
}
