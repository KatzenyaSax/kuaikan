import { useState } from 'react'
import { Link } from 'react-router'
import {
  AtSign,
  Bell,
  CheckCheck,
  Heart,
  MessageCircle,
  Sparkles,
  UserPlus,
} from 'lucide-react'
import { useAiStore } from '@/features/ai/ai-store'
import {
  MESSAGE_TABS,
  unreadCountOf,
  useMarkRead,
  useMessages,
  useReadAll,
  useUnread,
} from '@/features/notification/api'
import type { MessageType, MessageView } from '@/features/notification/api'
import { Inside } from '@/features/rank/edition'
import { Avatar } from '@/shared/ui/avatar'
import { Button } from '@/shared/ui/button'
import { Empty } from '@/shared/ui/empty'
import { Sheet } from '@/shared/ui/sheet'
import { Skeleton } from '@/shared/ui/skeleton'
import { relativeTime } from '@/shared/lib/time'
import { cn } from '@/shared/lib/cn'
export { LiveMessageToast } from '@/features/notification/live-toast'

function messageHref(m: MessageView): string | null {
  if (m.type === 'FOLLOW') {
    return m.actorId ? `/u/${encodeURIComponent(m.actorId)}` : null
  }
  if (!m.communityName || !m.postId) return null
  const base = `/c/${encodeURIComponent(m.communityName)}/p/${encodeURIComponent(m.postId)}`
  const params = new URLSearchParams()
  if (m.commentId) params.set('comment', m.commentId)
  if (m.rootCommentId) params.set('root', m.rootCommentId)
  const qs = params.toString()
  return qs ? `${base}?${qs}` : base
}

function messageActionText(m: MessageView): string {
  switch (m.type) {
    case 'LIKE':
      return m.targetType === 'COMMENT' ? '赞了你的评论' : '赞了你的帖子'
    case 'COMMENT':
      return m.rootCommentId ? '回复了你的评论' : '评论了你的帖子'
    case 'MENTION':
      return '在讨论中 @ 提到了你'
    case 'FOLLOW':
      return '关注了你'
    case 'SYSTEM':
      return '系统消息'
    default:
      return '发来一条新动态'
  }
}

function MessageTypeIcon({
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

export function MessageDrawer({
  open,
  onClose,
  initialTab,
  sseConnected,
}: {
  open: boolean
  onClose: () => void
  initialTab?: MessageType | undefined
  sseConnected: boolean
}) {
  const [tab, setTab] = useState<MessageType>(initialTab ?? 'LIKE')
  const { data: unread } = useUnread()
  const { data, isPending, isError, fetchNextPage, hasNextPage, isFetchingNextPage } =
    useMessages(tab, open)
  const markRead = useMarkRead()
  const readAll = useReadAll()

  const items = data?.pages.flatMap((p) => p.items ?? []) ?? []
  const totalUnread = unread?.total ?? 0

  return (
    <Sheet
      open={open}
      onClose={onClose}
      testId="message-drawer"
      title={
        <span className="inline-flex items-center gap-2">
          <Bell className="h-4 w-4 text-primary" />
          <span>消息</span>
          {sseConnected && (
            <span className="inline-flex items-center gap-1 border border-success/40 bg-[var(--color-success-soft)] px-1.5 py-0.5 font-mono text-[10px] font-bold text-success">
              <span className="animate-kk-pulse h-1.5 w-1.5 bg-success" />
              实时
            </span>
          )}
        </span>
      }
      subtitle={totalUnread > 0 ? `未读 ${String(totalUnread)}` : '已全部读完'}
      headerAction={
        <div className="flex items-center gap-1">
          <Button
            size="sm"
            variant="ghost"
            data-testid="btn-ai-unread-summary"
            onClick={() => {
              onClose()
              useAiStore.getState().openDrawer({
                intent: 'UNREAD_SUMMARY',
                prompt: '请帮我速览当前的未读消息并给出回复建议。',
                pageContext: { type: 'OTHER' },
              })
            }}
          >
            <Sparkles className="h-3.5 w-3.5 text-primary" />
            AI 速览
          </Button>
          <Button
            size="sm"
            variant="ghost"
            data-testid="btn-read-all"
            disabled={totalUnread === 0 || readAll.isPending}
            onClick={() => readAll.mutate()}
          >
            <CheckCheck className="h-3.5 w-3.5" />
            全读
          </Button>
        </div>
      }
    >
      {/* 五类信号切页 */}
      <div className="hairline-grid mb-4 grid-cols-5">
        {MESSAGE_TABS.map((t) => {
          const active = tab === t.key
          const count = unreadCountOf(unread, t.key)
          return (
            <button
              key={t.key}
              type="button"
              onClick={() => setTab(t.key)}
              className={cn(
                'relative flex cursor-pointer flex-col items-center justify-center gap-1 py-2.5 text-[11px] font-semibold transition-colors',
                active
                  ? 'bg-[var(--accent)] text-[var(--accent-fg)]'
                  : 'bg-[var(--bg-surface)] text-muted-foreground hover:bg-[var(--bg-surface-hover)] hover:text-foreground',
              )}
            >
              <MessageTypeIcon type={t.key} className="h-3.5 w-3.5" />
              <span>{t.label}</span>
              {count > 0 && (
                <span
                  className="tabular-nums absolute top-1 right-1 flex h-4 min-w-4 items-center justify-center px-1 font-mono text-[9px] font-bold text-white"
                  style={{ backgroundColor: 'var(--ink)' }}
                >
                  {count > 99 ? '99+' : count}
                </span>
              )}
            </button>
          )
        })}
      </div>

      {/* 列表区 */}
      {isPending ? (
        <div className="space-y-2">
          {Array.from({ length: 4 }).map((_, i) => (
            <Skeleton key={i} className="h-20 w-full" />
          ))}
        </div>
      ) : isError ? (
        <Empty title="消息加载失败" description="请稍后刷新重试。" />
      ) : items.length === 0 ? (
        <>
          <Empty title={'暂无「' + MESSAGE_TABS.find((t) => t.key === tab)?.label + '」消息'} />
          <Inside onNavigate={onClose} />
          <footer className="colophon">
            <Link className="nameplate" to="/" onClick={onClose}>Kuaikan</Link>
            <p>快看社群 · 每条都有出处</p>
          </footer>
        </>
      ) : (
        <div data-testid="message-list" className="divide-y divide-[var(--line)] border border-[var(--line)]">
          {items.map((m) => {
            const href = messageHref(m)
            const isUnread = !m.readAt
            const actorName = m.actorNickname || '系统'

            const inner = (
              <div
                className={cn(
                  'group relative flex items-start gap-3 p-3.5 transition-colors',
                  isUnread
                    ? 'bg-[var(--bg-surface-hover)]'
                    : 'bg-[var(--bg-surface)] hover:bg-[var(--bg-surface-hover)]',
                )}
              >
                {isUnread && (
                  <span
                    className="absolute inset-y-0 left-0 w-[3px]"
                    style={{ backgroundColor: 'var(--ink)' }}
                  />
                )}

                <div className="relative shrink-0">
                  <Avatar name={actorName} src={m.actorAvatar} size="sm" />
                  <span
                    className="absolute -right-1 -bottom-1 flex h-4 w-4 items-center justify-center text-white"
                    style={{ backgroundColor: 'var(--ink)' }}
                  >
                    <MessageTypeIcon type={m.type} className="h-2.5 w-2.5" />
                  </span>
                </div>

                <div className="min-w-0 flex-1 space-y-1">
                  <div className="flex items-center justify-between gap-2">
                    <p className="truncate text-xs text-foreground">
                      <span className="font-bold">{actorName}</span>{' '}
                      <span className="text-muted-foreground">{messageActionText(m)}</span>
                    </p>
                    <span className="tabular-nums shrink-0 font-mono text-[10px] text-muted-foreground">
                      {relativeTime(m.createdAt)}
                    </span>
                  </div>

                  {m.targetTitle && (
                    <p className="truncate text-xs font-semibold text-secondary-foreground">
                      《{m.targetTitle}》
                    </p>
                  )}

                  {m.excerpt && (
                    <p className="line-clamp-2 border-l-2 border-[var(--line-strong)] bg-[var(--bg-input)] px-2.5 py-1.5 text-xs leading-relaxed text-muted-foreground">
                      {m.excerpt}
                    </p>
                  )}

                  {m.communityName && (
                    <span className="inline-block font-mono text-[10px] font-semibold text-primary">
                      #{m.communityName}
                    </span>
                  )}
                </div>
              </div>
            )

            const handleOpen = () => {
              if (isUnread && m.id) {
                markRead.mutate(m.id)
              }
              onClose()
            }

            return (
              <div key={m.id} data-testid="message-item" className="cv-auto">
                {href ? (
                  <Link
                    to={href}
                    data-testid="message-link"
                    onClick={handleOpen}
                    className="block"
                  >
                    {inner}
                  </Link>
                ) : (
                  <div onClick={handleOpen} className="cursor-pointer">
                    {inner}
                  </div>
                )}
              </div>
            )
          })}

          {hasNextPage && (
            <div className="bg-[var(--bg-input)] p-3 text-center">
              <Button
                variant="secondary"
                size="sm"
                disabled={isFetchingNextPage}
                onClick={() => void fetchNextPage()}
              >
                {isFetchingNextPage ? '加载中…' : '加载更多消息'}
              </Button>
            </div>
          )}
        </div>
      )}
    </Sheet>
  )
}
