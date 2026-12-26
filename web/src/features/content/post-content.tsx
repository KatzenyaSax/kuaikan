import { memo } from 'react'
import { Link, useParams } from 'react-router'
import { useHotRank } from '@/features/rank/api'
import { Headline } from '@/features/rank/edition'
import { ScoreSparkline } from '@/features/rank/score-chart'
import ReactMarkdown from 'react-markdown'
import type { Components } from 'react-markdown'
import remarkGfm from 'remark-gfm'
import { ShieldBan, Trash2 } from 'lucide-react'
import type { PostDetail, UserSummary } from '@/features/content/api'
import { FollowButton } from '@/features/social/follow-button'
import { Avatar } from '@/shared/ui/avatar'
import { Button } from '@/shared/ui/button'
import { absoluteDateTime } from '@/shared/lib/time'

const REMARK_PLUGINS = [remarkGfm]
const MARKDOWN_COMPONENTS: Components = {
  img: ({ ...props }) => <img loading="lazy" decoding="async" {...props} />,
}

export const PostContent = memo(function PostContent({
  post,
  author,
  authorPending,
  followState,
  isAuthor,
  isCommunityAdmin,
  onDeletePost,
  onBanAuthor,
}: {
  post: PostDetail
  author: UserSummary | null
  authorPending: boolean
  followState?: { following: boolean; followedBy: boolean } | undefined
  isAuthor: boolean
  isCommunityAdmin: boolean
  onDeletePost: () => void
  onBanAuthor?: (() => void) | undefined
}) {
  const { name } = useParams()
  const { data } = useHotRank('week')
  const rank = data?.items?.find((p) => p.postId === post.id)
  const showAdminDelete = isCommunityAdmin && !isAuthor
  const showAdminBan =
    isCommunityAdmin && !isAuthor && Boolean(post.authorId) && Boolean(onBanAuthor)

  return (
    <article className="story">
      <header>
        <div className="kicker">
          <Link to={'/c/' + encodeURIComponent(name ?? '')}>{name}</Link>
          <span className="kicker-rule" />
          <span>{post.viewCount} 次浏览</span>
        </div>
        <div className="headline-row">
          <h1 data-testid="post-title"><Headline text={post.title} /></h1>
          {rank && <ScoreSparkline post={rank} items={data?.items ?? []} />}
        </div>
        <div className="flex flex-wrap items-center justify-between gap-3">
          {/* 作者与发布时间 */}
          <div className="flex flex-wrap items-center gap-3">
            {author && post.authorId ? (
              <Link
                to={`/u/${encodeURIComponent(post.authorId)}`}
                data-testid="post-author-link"
                className="group inline-flex items-center gap-2.5"
              >
                <Avatar name={author.nickname ?? '?'} src={author.avatarUrl} size="sm" />
                <div>
                  <span
                    data-testid="post-author"
                    className="block text-sm font-bold text-foreground transition-colors group-hover:text-primary"
                  >
                    {author.nickname}
                  </span>
                  <span
                    data-testid="post-time"
                    className="tabular-nums font-mono text-[11px] text-muted-foreground"
                  >
                    {absoluteDateTime(post.createdAt)}
                  </span>
                </div>
              </Link>
            ) : (
              <div className="inline-flex items-center gap-2.5">
                <Avatar name={authorPending ? "…" : "注销"} size="sm" />
                <div>
                  <span
                    data-testid="post-author-deleted"
                    className="block text-sm font-medium text-muted-foreground"
                  >
                    {authorPending ? '正在加载作者…' : '已注销用户'}
                  </span>
                  <span
                    data-testid="post-time"
                    className="tabular-nums font-mono text-[11px] text-muted-foreground"
                  >
                    {absoluteDateTime(post.createdAt)}
                  </span>
                </div>
              </div>
            )}

            {post.authorId && author && (
              <FollowButton
                targetUserId={post.authorId}
                following={Boolean(followState?.following)}
                followedBy={Boolean(followState?.followedBy)}
                size="sm"
              />
            )}
          </div>

          {/* 帖子管理 */}
          <div className="flex flex-wrap items-center gap-2">
            {isAuthor && (
              <Button
                variant="ghost"
                size="sm"
                onClick={onDeletePost}
                className="text-danger hover:text-danger"
              >
                <Trash2 className="h-3.5 w-3.5" />
                删除帖子
              </Button>
            )}

            {showAdminDelete && (
              <Button
                variant="danger"
                size="sm"
                data-testid="admin-delete-post"
                onClick={onDeletePost}
              >
                <Trash2 className="h-3.5 w-3.5" />
                管理员删帖
              </Button>
            )}

            {showAdminBan && (
              <Button
                variant="danger"
                size="sm"
                data-testid="admin-ban-post-author"
                onClick={onBanAuthor}
              >
                <ShieldBan className="h-3.5 w-3.5" />
                封禁作者
              </Button>
            )}
          </div>
        </div>
      </header>

      <div data-testid="post-body" className="prose-aurora">
        <ReactMarkdown remarkPlugins={REMARK_PLUGINS} components={MARKDOWN_COMPONENTS}>
          {post.body ?? ''}
        </ReactMarkdown>
      </div>
    </article>
  )
})
