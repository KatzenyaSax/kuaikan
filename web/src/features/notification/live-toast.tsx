import { AtSign, Heart, MessageCircle, Sparkles, UserPlus, X } from 'lucide-react'
import type { LiveSseEvent, MessageType } from '@/features/notification/api'
import { MESSAGE_TABS } from './api'

export function MessageTypeIcon({
  type,
  className = 'h-3.5 w-3.5',
}: {
  type?: string | undefined
  className?: string
}) {
  switch (type) {
    case 'LIKE':
      return <Heart className={className} />
    case 'COMMENT':
      return <MessageCircle className={className} />
    case 'MENTION':
      return <AtSign className={className} />
    case 'FOLLOW':
      return <UserPlus className={className} />
    default:
      return <Sparkles className={className} />
  }
}

export function LiveMessageToast({
  event,
  onDismiss,
  onOpenDrawer,
}: {
  event: LiveSseEvent | null
  onDismiss: () => void
  onOpenDrawer: (tab?: MessageType) => void
}) {
  if (!event) return null
  const label = MESSAGE_TABS.find((t) => t.key === event.type)?.label ?? '系统'

  return (
    <div
      key={event.receivedAt}
      className="mono-panel-strong animate-kk-toast-in fixed top-16 right-4 z-50 w-80 overflow-hidden rounded-[2px] border-l-2 p-3.5"
      style={{ borderLeftColor: 'var(--ink)' }}
    >
      <div className="flex items-start gap-3">
        <span
          className="flex h-8 w-8 shrink-0 items-center justify-center text-white"
          style={{ backgroundColor: 'var(--ink)' }}
        >
          <MessageTypeIcon type={event.type} className="h-4 w-4" />
        </span>
        <button
          type="button"
          onClick={() => {
            onOpenDrawer(event.type)
            onDismiss()
          }}
          className="min-w-0 flex-1 cursor-pointer text-left"
        >
          <p className="font-mono text-xs font-bold text-foreground">
            新的「{label}」动态
          </p>
          <p className="mt-0.5 text-xs text-muted-foreground">查看消息</p>
        </button>
        <button
          type="button"
          onClick={onDismiss}
          aria-label="关闭通知"
          className="cursor-pointer p-1 text-muted-foreground hover:text-foreground"
        >
          <X className="h-3.5 w-3.5" />
        </button>
      </div>
      <div
        className="animate-kk-progress-5s mt-3 h-[2px] origin-left"
        style={{ backgroundColor: 'var(--ink)' }}
      />
    </div>
  )
}
