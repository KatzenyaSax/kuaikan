import { useMemo } from 'react'
import { Link, useParams } from 'react-router'
import { MessageSquareText } from 'lucide-react'
import { prefetchRoutePath } from '@/app/route-loaders'
import { usePostList, useUserSummaries } from '@/features/content/api'
import type { UserSummary } from '@/features/content/api'
import { Avatar } from '@/shared/ui/avatar'
import { Button } from '@/shared/ui/button'
import { Empty } from '@/shared/ui/empty'
import { Skeleton } from '@/shared/ui/skeleton'
import { relativeTime } from '@/shared/lib/time'
import { cn } from '@/shared/lib/cn'

export function PostList({
  communityId,
  communityName,
}: {
  communityId: string | undefined
  communityName: string
}) {
  const { postId: activePostId } = useParams()
  const { data, isPending, isError, fetchNextPage, hasNextPage, isFetchingNextPage, refetch } =
    usePostList(communityId)

  const items = useMemo(() => data?.pages.flatMap((p) => p.items ?? []) ?? [], [data])
  const authorIds = useMemo(() => items.map((p) => p.authorId), [items])
  const { data: authors, isPending: authorsPending } = useUserSummaries(authorIds)
  const authorById = useMemo(() => {
    const map = new Map<string, UserSummary>()
    for (const u of authors ?? []) {
      if (u.userId) map.set(u.userId, u)
    }
    return map
  }, [authors])

  if (isPending) {
    return (
      <div className="divide-y divide-[var(--line)] border-b border-[var(--line)]">
        {Array.from({ length: 5 }).map((_, i) => (
          <div key={i} className="p-3.5">
            <Skeleton className="h-14 w-full" />
          </div>
        ))}
      </div>
    )
  }

  if (isError) {
    return (
      <Empty
        testId="post-list-error"
        title="帖子列表加载失败"
        description="请稍后重试。"
        action={
          <Button variant="secondary" size="sm" onClick={() => void refetch()}>
            重新加载
          </Button>
        }
      />
    )
  }

  if (items.length === 0) {
    return (
      <Empty
        testId="post-list-empty"
        title="还没有帖子"
        description="加入社群后发布第一篇讨论帖吧。"
        icon={<MessageSquareText className="h-5 w-5" />}
      />
    )
  }

  return (
    <div
      data-testid="post-list"
      className="divide-y divide-[var(--line)] border-b border-[var(--line)]"
    >
      {items.map((post) => {
        const author = post.authorId ? authorById.get(post.authorId) : undefined
        const nick = author?.nickname ?? (authorsPending ? '…' : '已注销用户')
        const isActive = Boolean(activePostId && activePostId === post.id)
        const href = `/c/${encodeURIComponent(communityName)}/p/${encodeURIComponent(post.id ?? '')}`

        return (
          <Link
            key={post.id}
            to={href}
            data-testid="post-list-item"
            onPointerEnter={() => {
              prefetchRoutePath(href)
            }}
            className={cn(
              'cv-auto group relative block py-3 transition-colors',
              isActive
                ? 'bg-[var(--bg-surface-hover)]'
                : 'hover:bg-[var(--bg-surface-hover)]',
            )}
          >
            <h3
              data-testid="post-list-title"
              className={cn(
                'line-clamp-2 font-display text-[16px] font-semibold leading-snug transition-colors',
                isActive ? 'text-primary' : 'text-foreground group-hover:text-primary',
              )}
            >
              {post.title}
            </h3>
            <div className="mt-2 flex items-center justify-between gap-2 text-[11px] text-muted-foreground">
              <span className="inline-flex min-w-0 items-center gap-1.5">
                <Avatar name={nick} src={author?.avatarUrl} size="xs" />
                <span className="truncate">{nick}</span>
              </span>
              <span className="tabular-nums shrink-0 font-mono text-[10px]">
                {relativeTime(post.createdAt)}
              </span>
            </div>
          </Link>
        )
      })}

      {hasNextPage && (
        <div className="bg-[var(--bg-input)] p-2.5 text-center">
          <Button
            variant="secondary"
            size="sm"
            data-testid="btn-load-more"
            disabled={isFetchingNextPage}
            onClick={() => void fetchNextPage()}
            className="w-full"
          >
            {isFetchingNextPage ? '加载中…' : '加载更多帖子'}
          </Button>
        </div>
      )}
    </div>
  )
}
