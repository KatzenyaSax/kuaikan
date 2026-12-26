import { Link } from 'react-router'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useCommunityList } from '@/features/community/api'
import { useUserSummaries } from '@/features/content/api'
import type { PostSummary, UserSummary } from '@/features/content/api'
import { Empty } from '@/shared/ui/empty'
import { Skeleton } from '@/shared/ui/skeleton'
import { relativeTime } from '@/shared/lib/time'

export function PostFeed({
  posts,
  isPending = false,
  emptyTitle = '暂无帖子',
  emptyDescription = '这里还没有人发帖，去感兴趣的社群开启第一场讨论吧。',
  testId = 'post-feed',
  showCommunity = true,
  knownAuthors,
}: {
  posts: PostSummary[]
  isPending?: boolean
  emptyTitle?: string
  emptyDescription?: string
  testId?: string
  showCommunity?: boolean
  knownAuthors?: ReadonlyArray<UserSummary> | undefined
}) {
  const authors = new Map(knownAuthors?.map((u) => [u.userId, u]))
  const { data: users } = useUserSummaries(posts.map((p) => p.authorId).filter((id) => !authors.has(id)))
  const { data } = useCommunityList(null)
  for (const u of users ?? []) authors.set(u.userId, u)
  if (isPending) return <Skeleton className="h-44" />
  if (!posts.length) return <Empty title={emptyTitle} description={emptyDescription} testId={testId} />

  return (
    <div className="dispatches" data-testid={testId}>
      {posts.map((post) => {
        const nick = authors.get(post.authorId)?.nickname
        const name = data?.items?.find((c) => c.id === post.communityId)?.name
        const href = name && post.id ? '/c/' + encodeURIComponent(name) + '/p/' + post.id : null
        return (
          <article key={post.id}>
            <div className="dispatch-meta">
              {showCommunity && name && <Link to={'/c/' + encodeURIComponent(name)}>{name}</Link>}
              {nick && post.authorId && <Link to={'/u/' + post.authorId}>{nick}</Link>}
              <time>{relativeTime(post.createdAt)}</time>
            </div>
            <h3>{href ? <Link to={href} onPointerEnter={() => prefetchRoutePath(href)}>{post.title}</Link> : post.title}</h3>
          </article>
        )
      })}
    </div>
  )
}
