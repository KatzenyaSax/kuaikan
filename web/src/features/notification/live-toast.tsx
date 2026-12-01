import {
  AtSign,
  Heart,
  MessageCircle,
  Sparkles,
  UserPlus,
  X,
} from 'lucide-react'
import type { LiveSseEvent, MessageType } from '@/features/notification/api'
import { MESSAGE_SEMANTICS } from '@/shared/theme/community-chroma'

function MessageTypeIcon({ type, className = 'h-3.5 w-3.5' }: { type?: string | undefined; className?: string }) {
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

function getSemantic(type?: string | undefined) {
  if (type && type in MESSAGE_SEMANTICS) {
    return MESSAGE_SEMANTICS[type as MessageType]
  }
  return MESSAGE_SEMANTICS.SYSTEM
}

/**
 * 右上角实时 SSE 悬浮流光 Toast：收到新赞/评/@/关注时立即流光弹出，点击直达消息抽屉。
 */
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
  const sem = getSemantic(event.type)

  return (
    <div
      key={event.receivedAt}
      className="glass-panel-strong animate-kk-toast-in fixed top-20 right-5 z-50 w-80 overflow-hidden rounded-2xl p-3.5 shadow-2xl"
      style={{ borderColor: sem.border }}
    >
      <div className="flex items-start gap-3">
        <span
          className="flex h-9 w-9 shrink-0 items-center justify-center rounded-xl text-white shadow-md"
          style={{ background: sem.gradient }}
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
          <p className="text-xs font-bold text-foreground">
            收到新的「{sem.label}」动态
          </p>
          <p className="mt-0.5 text-xs text-muted-foreground">
            点击立即打开消息中心查看详情
          </p>
        </button>
        <button
          type="button"
          onClick={onDismiss}
          aria-label="关闭通知"
          className="cursor-pointer rounded-lg p-1 text-muted-foreground hover:text-foreground"
        >
          <X className="h-3.5 w-3.5" />
        </button>
      </div>
      {/* 底部倒计时流光条 */}
      <div
        className="animate-kk-progress-5s mt-3 h-0.5 origin-left rounded-full"
        style={{ background: sem.gradient }}
      />
    </div>
  )
}
