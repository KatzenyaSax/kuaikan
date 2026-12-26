import { Link, useSearchParams } from 'react-router'
import { useHotRank, type HotRange } from '@/features/rank/api'
import { RankList, storyUrl } from '@/features/rank/edition'
import { ScoreChart } from '@/features/rank/score-chart'
import { Empty } from '@/shared/ui/empty'
import { Segmented } from '@/shared/ui/segmented'
import { Skeleton } from '@/shared/ui/skeleton'

export function HotPage() {
  const [params, setParams] = useSearchParams()
  const range: HotRange = params.get('range') === 'week' ? 'week' : 'day'
  const { data, isPending, isError } = useHotRank(range)
  const week = useHotRank('week')
  const items = data?.items ?? []
  const top = items[0]
  const leader = top && storyUrl(top)
  const extra = range === 'day' && items.length < 4
    ? week.data?.items?.filter((item) => !items.some((p) => p.postId === item.postId)).slice(0, 6) : null
  return (
    <div data-testid="hot-page" className="reading-width">
      <header className="page-heading">
        <h1>社群热榜</h1>
        <Segmented value={range} onChange={(value: HotRange) => setParams({ range: value })}
          options={[{ value: 'day', label: '今日热榜' }, { value: 'week', label: '本周热榜' }]} />
      </header>
      {isPending ? <Skeleton className="h-60" /> : isError ? (
        <Empty title="热榜暂时无法加载" description="请稍后重试。" />
      ) : !items.length ? (
        <Empty title={range === 'day' ? '今日热榜暂时空缺' : '本周热榜暂时空缺'} />
      ) : (
        <>
          {top && leader && items.length > 1 && (
            <div className="rank-feature" data-testid="hot-item">
              <div className="figure-number"><strong>{top.score?.toFixed(1)}</strong> 榜首热度</div>
              <h2><Link to={leader}>{top.title}</Link></h2>
            </div>
          )}
          <ScoreChart items={items} range={range} />
          <div className="section-heading"><h2>{range === 'day' ? '今日' : '本周'}排名</h2><span>热度</span></div>
          <RankList items={leader && items.length > 1 ? items.slice(1) : items} />
        </>
      )}
      {extra && extra.length > 0 && (
        <section className="inside">
          <div className="section-heading"><h2>本周其他热帖</h2><Link to="/hot?range=week">完整周榜 →</Link></div>
          <RankList items={extra} />
        </section>
      )}
    </div>
  )
}
