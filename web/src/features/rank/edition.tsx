import { Link } from 'react-router'
import { Scissors } from 'lucide-react'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useCommunityList } from '@/features/community/api'
import { useHotRank, type HotItem } from './api'
import { Avatar } from '@/shared/ui/avatar'

export function storyUrl(item: HotItem) {
  return item.communityName && item.postId
    ? '/c/' + encodeURIComponent(item.communityName) + '/p/' + encodeURIComponent(item.postId)
    : null
}

export function Headline({ text }: { text: string | undefined }) {
  return text?.split(/(?<=[，。？！])/).map((part, i) => <span key={i}>{part}</span>)
}

// 优先选不同社群中标题完整的热门帖子，保留原榜单名次和原文。
export function frontStories(items: HotItem[]) {
  const available = items.filter((p) => p.title && storyUrl(p))
  const selected = new Map<string, HotItem>()
  for (const post of available) {
    if (post.communityName && !selected.has(post.communityName) &&
        (post.title?.replace(/[\s.。…]/g, '').length ?? 0) >= 12) {
      selected.set(post.communityName, post)
    }
    if (selected.size === 3) break
  }
  const top = [...selected.values()]
  return [...top, ...available.filter((p) => !top.includes(p))].slice(0, 3)
}

export function RankList({ items, onNavigate }: { items: HotItem[]; onNavigate?: (() => void) | undefined }) {
  const { data } = useCommunityList(null)
  return (
    <ol className="agate" data-testid="hot-list">
      {items.map((item) => {
        const to = storyUrl(item)
        const community = data?.items?.find((c) => c.name === item.communityName)
        const row = (
          <>
            <span className="position">{item.rank}</span>
            <Avatar name={item.communityName || '佚'} src={community?.avatarUrl} size="xs" />
            <span className="agate-title">{item.title}</span>
            <span className="agate-source">{item.communityName}</span>
            <strong>{item.score?.toFixed(1)}</strong>
          </>
        )
        return (
          <li key={item.postId} data-testid="hot-item">
            {to ? <Link to={to} onClick={onNavigate} onPointerEnter={() => prefetchRoutePath(to)}>{row}</Link> : <div>{row}</div>}
          </li>
        )
      })}
    </ol>
  )
}

export function Clipping() {
  const { data } = useHotRank('week')
  const post = frontStories(data?.items ?? [])[0]
  const to = post && storyUrl(post)
  return (
    <div className="clipping">
      <span className="scissors"><Scissors size={14} /> 沿虚线剪下</span>
      <h3>剪报夹</h3>
      <p>点帖子下方的「收藏」，就能把文章留在这里。</p>
      {post && to && (
        <Link to={to} className="sample">
          <div className="kicker">剪报样张 · {post.communityName}</div>
          <div className="sample-line">
            <strong>{post.title}</strong>
            {post.score != null && <small>热度 {post.score.toFixed(1)}</small>}
          </div>
        </Link>
      )}
    </div>
  )
}

export function Inside({ skipLead = false, onNavigate }: { skipLead?: boolean; onNavigate?: () => void }) {
  const { data } = useHotRank('week')
  const items = data?.items ?? []
  const skip = skipLead ? frontStories(items)[0]?.postId : null
  const stories = items.filter((p) => p.postId !== skip && storyUrl(p)).slice(0, 3)
  if (!stories.length) return null
  return (
    <section className="inside">
      <div className="section-heading">
        <h2>本周热读</h2>
        <Link to="/hot?range=week" onClick={onNavigate}>完整周榜 →</Link>
      </div>
      <RankList items={stories} onNavigate={onNavigate} />
    </section>
  )
}
