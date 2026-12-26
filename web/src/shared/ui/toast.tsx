import { AlertCircle, CheckCircle2, Info, X } from 'lucide-react'
import { cn } from '@/shared/lib/cn'

export type ToastTone = 'info' | 'success' | 'danger'

export function Toast({
  message,
  tone = 'info',
  onClose,
  testId,
  className,
}: {
  message: string | null | undefined
  tone?: ToastTone
  onClose?: () => void
  testId?: string | undefined
  className?: string
}) {
  if (!message) return null

  const Icon = tone === 'danger' ? AlertCircle : tone === 'success' ? CheckCircle2 : Info
  const toneClass =
    tone === 'danger'
      ? 'border-danger/55 bg-[var(--color-danger-soft)] text-danger'
      : tone === 'success'
        ? 'border-success/50 bg-[var(--color-success-soft)] text-success'
        : 'border-[var(--accent)] bg-[var(--color-primary-soft)] text-foreground'

  return (
    <div
      role={tone === 'danger' ? 'alert' : 'status'}
      data-testid={testId ?? (tone === 'danger' ? 'toast-error' : 'toast')}
      className={cn(
        'animate-kk-scale-in flex items-center gap-2.5 rounded-[2px] border border-l-2 px-3.5 py-2.5 text-xs font-medium sm:text-sm',
        toneClass,
        className,
      )}
    >
      <Icon className="h-4 w-4 shrink-0" />
      <span className="flex-1 leading-snug">{message}</span>
      {onClose && (
        <button
          type="button"
          onClick={onClose}
          aria-label="关闭提示"
          className="cursor-pointer p-1 opacity-75 transition-opacity hover:opacity-100"
        >
          <X className="h-3.5 w-3.5" />
        </button>
      )}
    </div>
  )
}
