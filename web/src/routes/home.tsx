import { useState } from 'react'
import { Link } from 'react-router'
import { useQuery } from '@tanstack/react-query'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useSession } from '@/features/auth/session'
import { useCommunityList } from '@/features/community/api'
import { useLatestPosts } from '@/features/content/api'
import { PostFeed } from '@/features/content/post-feed'
import { useHotRank, type HotItem } from '@/features/rank/api'
import { frontStories, Headline, RankList, storyUrl } from '@/features/rank/edition'
import { ScoreSparkline } from '@/features/rank/score-chart'
import type { SearchPageResult } from '@/features/search/api'
import { api } from '@/shared/api/client'
import { relativeTime } from '@/shared/lib/time'
import { Avatar } from '@/shared/ui/avatar'
import { Empty } from '@/shared/ui/empty'
import { Skeleton } from '@/shared/ui/skeleton'

// 详情接口会增加阅读计数。只用同一帖子的公开搜索摘要，索引降级时仍显示标题。
function useExcerpt(post: HotItem) {
  const q = post.title?.slice(0, 80) ?? ''
  return useQuery({
    queryKey: ['edition', 'excerpt', post.postId, q],
    enabled: Boolean(q && post.postId),
    staleTime: 300_000,
    retry: false,
    queryFn: async () => {
      const params = new URLSearchParams({ q, limit: '3' })
      const result = await api.get<SearchPageResult>('/api/search/posts?' + params.toString())
      return result.items?.find((item) => item.postId === post.postId) ?? null
    },
  })
}

function Story({ post, ranking }: { post: HotItem; ranking?: HotItem[] }) {
  const { data } = useExcerpt(post)
  const { data: communities } = useCommunityList(null)
  const community = communities?.items?.find((c) => c.name === post.communityName)
  const href = storyUrl(post)
  if (!href) return null
  const storyLink = { to: href, onPointerEnter: () => prefetchRoutePath(href) }
  const excerpt = data?.bodySnippet?.replace(/[\uE000\uE001*`~]/g, '').replace(/^#+\s*/, '').trim()
  return (
    <article className={ranking ? 'lead' : 'secondary'}>
      <div className="kicker">
        {ranking ? '头版精选' : '周榜第 ' + String(post.rank) + ' 名'}
        <span className="kicker-rule" />
        <Link to={'/c/' + encodeURIComponent(post.communityName ?? '')}>{post.communityName}</Link>
      </div>
      {ranking ? (
        <>
          <div className="headline-row">
            <Link className="headline-link" {...storyLink}>
              <h1 data-testid="home-hero-title"><Headline text={post.title} /></h1>
            </Link>
            <ScoreSparkline post={post} items={ranking} />
          </div>
          {excerpt && <Link className="summary" {...storyLink} tabIndex={-1}>{excerpt}</Link>}
        </>
      ) : (
        <Link className="headline-link" {...storyLink}>
          <h2>{post.title}</h2>
          {excerpt && <p className="summary">{excerpt}</p>}
        </Link>
      )}
      <div className="story-meta">
        {!ranking && <Avatar name={post.communityName ?? ''} src={community?.avatarUrl} size="xs" />}
        {post.authorId && data?.authorNickname && (
          <Link to={'/u/' + encodeURIComponent(post.authorId)}>{data.authorNickname}</Link>
        )}
        {data?.createdAt && <time>{relativeTime(data.createdAt)}</time>}
        <Link to={href} className="read-link">{ranking ? '阅读全文 →' : '阅读 →'}</Link>
      </div>
    </article>
  )
}

export function HomePage() {
  const [expanded, setExpanded] = useState(false)
  const isAuth = useSession((s) => s.status === 'authenticated')
  const communities = useCommunityList(null)
  const latest = useLatestPosts(16)
  const week = useHotRank('week')
  const ranking = week.data?.items ?? []
  const [lead, ...secondary] = frontStories(ranking)
  const featured = new Set([lead?.postId, ...secondary.map((p) => p.postId)])
  const latestItems = (latest.data ?? []).filter((p) => !featured.has(p.id))
  const recent = expanded ? latestItems : latestItems.slice(0, 7)
  const recentIds = new Set(latestItems.slice(0, 7).map((p) => p.id))
  const articles = ranking.filter((item) =>
    !featured.has(item.postId) && !recentIds.has(item.postId),
  ).slice(0, 10)

  return (
    <div data-testid="home-page" className="front-page">
      <div className="front-main">
        {week.isPending ? <Skeleton className="h-72" /> : lead ? (
          <>
            <Story post={lead} ranking={ranking} />
            {secondary.length > 0 && (
              <section className="columns" aria-label="更多精选">
                {secondary.map((post) => <Story key={post.postId} post={post} />)}
              </section>
            )}
          </>
        ) : (
          <section>
            <div className="section-heading"><h1>最新讨论</h1></div>
            <PostFeed posts={latestItems} isPending={latest.isPending} testId="latest-posts" />
          </section>
        )}
        {articles.length > 0 && (
          <section className="front-ranks">
            <div className="section-heading">
              <h2>周榜选读</h2>
              <Link to="/hot?range=week" data-testid="home-hero-browse">完整热榜 →</Link>
            </div>
            <RankList items={articles} />
          </section>
        )}
      </div>
      <aside className="front-side">
        {(lead || week.isPending) && (
          <section>
            <div className="section-heading">
              <h2>最新讨论</h2>
              <span>按发布时间</span>
            </div>
            <PostFeed posts={recent} isPending={latest.isPending} testId="latest-posts" />
            {latestItems.length > 7 && (
              <button className="text-link" aria-expanded={expanded} onClick={() => setExpanded(!expanded)}>
                {expanded ? '收起讨论' : '更多讨论 →'}
              </button>
            )}
          </section>
        )}
        <section>
          <div className="section-heading">
            <h2>社群索引</h2>
            <Link to="/c">全部社群 →</Link>
          </div>
          <div data-testid="community-list" className="index-list">
            {communities.data?.items?.map((c) => (
              <Link key={c.id} to={'/c/' + encodeURIComponent(c.name ?? '')} data-testid="community-card">
                <Avatar name={c.name ?? ''} src={c.avatarUrl} size="xs" />
                <b data-testid="community-card-name">{c.name}</b><span>{c.memberCount} 人</span>
              </Link>
            ))}
          </div>
          {communities.isError && <Empty title="暂时无法加载社群" />}
          {isAuth && <Link to="/c?create=1" className="text-link" data-testid="btn-new-community">创建社群 →</Link>}
        </section>
      </aside>
    </div>
  )
}
