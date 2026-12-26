import { useId } from 'react'
import { Link } from 'react-router'
import type { HotItem } from './api'

type Scored = HotItem & { score: number }

// 榜单按热度降序返回，图中从左到右由低到高。每个点代表一篇帖子。
function ascendingScores(items: HotItem[]) {
  return items.filter((p): p is Scored => p.score != null && Number.isFinite(p.score)).reverse()
}

export function ScoreSparkline({ items, post }: { items: HotItem[]; post: HotItem }) {
  if (post.score == null || !Number.isFinite(post.score)) return null

  const all = ascendingScores(items)
  const peers = post.communityName ? all.filter((p) => p.communityName === post.communityName) : []
  const local = peers.length >= 3
  const entries = local ? peers : all
  const index = entries.findIndex((p) => p.postId === post.postId)
  const low = entries[0]?.score ?? 0
  const high = entries.at(-1)?.score ?? 0
  const points = entries.map((p, i) => ({
    x: 4 + 92 * i / Math.max(1, entries.length - 1),
    y: high === low ? 50 : 85 - 75 * (p.score - low) / (high - low),
  }))
  const current = points[index]
  const score = post.score.toFixed(1)
  const rank = post.rank != null ? '周榜第 ' + post.rank + ' 名' : '周榜'
  const description = '本帖热度 ' + score + '，全站' + rank +
    (entries.length > 1 ? '。' + (local ? '本社群' : '全站') + '上榜帖子按热度由低到高排列，蓝点为本帖' : '')

  return (
    <Link to="/hot?range=week" className="score-spark" title={description} aria-label={description + '。查看完整周榜'}>
      <span className="spark-score"><strong>{score}</strong>热度</span>
      {current && entries.length > 1 && (
        <span className="spark-line" aria-hidden="true">
          <svg viewBox="0 0 100 100" preserveAspectRatio="none">
            <polyline points={points.map((p) => p.x + ',' + p.y).join(' ')} />
          </svg>
          <span style={{ left: current.x + '%', top: current.y + '%' }} />
        </span>
      )}
      <span className="spark-rank">{rank}</span>
    </Link>
  )
}

export function ScoreChart({ items, range }: { items: HotItem[]; range: 'week' | 'day' }) {
  const captionId = useId()
  const entries = ascendingScores(items)
  const first = entries[0]
  const last = entries.at(-1)
  if (!first || !last || entries.length < 2 || last.score <= 0) return null

  const name = range === 'week' ? '周榜' : '日榜'
  const high = last.score
  const unit = 10 ** Math.floor(Math.log10(high / 2))
  const step = Math.ceil(high / (2 * unit)) * unit
  const x = (i: number) => (i / (entries.length - 1)) * 100
  const y = (value: number) => 101 - value / (2 * step) * 65
  const points = entries.map((p, i) => x(i) + ',' + y(p.score))
  const delta = last.score - (entries.at(-2)?.score ?? 0)
  const note = delta > 0 ? '最高热度比第二名高 ' + delta.toFixed(1) + ' 分' : '前两名热度持平'
  const rangeLabel = '全站' + name
  return (
    <figure className="score-chart">
      <div className="plot" role="img" aria-describedby={captionId}
        aria-label={rangeLabel + '，' + note + '，热度从 ' + first.score.toFixed(1) + ' 到 ' + high.toFixed(1)}>
        {[step, 2 * step].map((n) => (
          <div key={n} className="grid-rule" style={{ top: y(n) }}><span>{Number(n.toPrecision(3))}</span></div>
        ))}
        <div className="chart-note" style={{ height: y(high) }}>
          <span>{note}</span><i />
        </div>
        <div className="series">
          <svg viewBox="0 0 100 120" preserveAspectRatio="none" aria-hidden="true">
            <polyline points={points.slice(0, -1).join(' ')} />
            <polyline points={points.slice(-2).join(' ')} stroke="var(--link)" />
          </svg>
          {entries.map((p, i) => (
            <span key={p.postId} style={{ top: y(p.score), left: x(i) + '%' }}
              className={i === entries.length - 1 ? 'plot-point peak' : 'plot-point'}
              title={p.title + ' · ' + p.score.toFixed(1)} />
          ))}
        </div>
        <div className="baseline"><span>最低 {first.score.toFixed(1)}</span><strong>最高 {high.toFixed(1)}</strong></div>
      </div>
      <figcaption id={captionId}>
        <span>{rangeLabel} · {entries.length} 篇帖子，热度从低到高</span>
        <Link to={'/hot?range=' + range}>来源：快看热榜</Link>
      </figcaption>
    </figure>
  )
}
