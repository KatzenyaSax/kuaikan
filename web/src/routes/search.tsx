import { Inside } from '@/features/rank/edition'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { ArrowUpRight, Filter, RefreshCw, Search } from 'lucide-react'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useCommunityList } from '@/features/community/api'
import { useSearchPosts } from '@/features/search/api'
import type { SearchSort } from '@/features/search/api'
import { HighlightedText } from '@/features/search/highlight'
import { Button } from '@/shared/ui/button'
import { Empty } from '@/shared/ui/empty'
import { Segmented } from '@/shared/ui/segmented'
import { Skeleton } from '@/shared/ui/skeleton'
import { relativeTime } from '@/shared/lib/time'

export function SearchPage() {
  const [params, setParams] = useSearchParams()
  const q = (params.get('q') ?? '').trim()
  const sort: SearchSort = params.get('sort') === 'latest' ? 'latest' : 'relevance'
  const communityId = params.get('communityId') ?? ''

  const [draft, setDraft] = useState(q)
  const [prevQ, setPrevQ] = useState(q)
  if (q !== prevQ) {
    setPrevQ(q)
    setDraft(q)
  }

  const { data: commPage } = useCommunityList(null)
  const communities = commPage?.items ?? []

  const search = useSearchPosts({
    q,
    sort,
    communityId,
  })

  const items = search.data?.pages.flatMap((p) => p.items ?? []) ?? []

  const updateParams = (patch: { q?: string; sort?: SearchSort; communityId?: string }) => {
    const next = new URLSearchParams(params)
    if (patch.q !== undefined) {
      if (patch.q.trim()) next.set('q', patch.q.trim())
      else next.delete('q')
    }
    if (patch.sort !== undefined) {
      if (patch.sort === 'latest') next.set('sort', 'latest')
      else next.delete('sort')
    }
    if (patch.communityId !== undefined) {
      if (patch.communityId) next.set('communityId', patch.communityId)
      else next.delete('communityId')
    }
    setParams(next)
  }

  return (
    <div data-testid="search-page" className="mx-auto max-w-4xl space-y-6">
      <header className="space-y-4 border-t-2 pt-3">
        <h1 className="text-[28px]">搜索帖子</h1>
        <form
          onSubmit={(e) => {
            e.preventDefault()
            updateParams({ q: draft })
          }}
          className="flex gap-2"
        >
          <div className="relative flex min-w-0 flex-1 items-center border border-[var(--line-strong)] bg-[var(--bg-input)] px-3.5 focus-within:border-[var(--accent)]">
            <Search className="mr-2.5 h-4 w-4 text-primary" />
            <input
              type="search"
              data-testid="search-input"
              value={draft}
              onChange={(e) => setDraft(e.target.value)}
              placeholder="搜索咖啡、摄影、Rust…"
              maxLength={100}
              className="h-11 min-w-0 w-full bg-transparent text-sm text-foreground placeholder:text-muted-foreground focus:outline-none"
            />
          </div>
          <Button type="submit" size="lg" className="shrink-0">
            搜索
          </Button>
        </form>

        <div className="flex flex-wrap items-center justify-between gap-3 border-t border-[var(--line)] pt-3.5">
          <div className="flex items-center gap-2">
            <Filter className="h-3.5 w-3.5 text-muted-foreground" />
            <select
              data-testid="search-community-select"
              value={communityId}
              onChange={(e) => updateParams({ communityId: e.target.value })}
              aria-label="按社群筛选"
              className="h-8 cursor-pointer rounded-[2px] border border-[var(--line-strong)] bg-[var(--bg-input)] px-2.5 font-mono text-xs font-medium text-foreground focus:border-[var(--accent)] focus:outline-none"
            >
              <option value="">全部社群</option>
              {communities.map((c) => (
                <option key={c.id} value={c.id ?? ''}>
                  {c.name}
                </option>
              ))}
            </select>
          </div>

          <Segmented
            size="sm"
            value={sort}
            onChange={(next) => updateParams({ sort: next })}
            options={[
              { value: 'relevance', label: '按相关度', testId: 'search-sort-relevance' },
              { value: 'latest', label: '按最新', testId: 'search-sort-latest' },
            ]}
          />
        </div>
      </header>

      {!q ? (
        <div data-testid="search-hint">
          <p className="text-sm text-muted-foreground">输入关键词查找讨论，或按 ⌘ K 快速跳转到社群。</p>
          <Inside />
        </div>
      ) : search.isPending ? (
        <div className="space-y-2">
          {Array.from({ length: 4 }).map((_, i) => (
            <Skeleton key={i} className="h-24 w-full" />
          ))}
        </div>
      ) : search.isError ? (
        <Empty
          testId="search-error"
          title="搜索暂时不可用"
          description="请稍后重试。"
          action={
            <Button
              variant="secondary"
              data-testid="search-retry"
              onClick={() => void search.refetch()}
            >
              <RefreshCw className="h-4 w-4" />
              重试搜索
            </Button>
          }
        />
      ) : items.length === 0 ? (
        <Empty
          testId="search-empty"
          title={`未找到与「${q}」匹配的帖子`}
          description="尝试更换更简短的关键词，或清除社群筛选条件。"
          icon={<Search className="h-5 w-5" />}
        />
      ) : (
        <div className="space-y-3">
          <div className="flex items-center justify-between px-0.5">
            <p data-testid="search-count" className="font-mono text-xs text-muted-foreground">
              已显示{' '}
              <span className="tabular-nums font-bold text-foreground">
                {String(items.length)}
              </span>{' '}
              条结果{search.hasNextPage ? '，下方还有更多' : ''}
            </p>
          </div>

          <div
            data-testid="search-result-list"
            className="divide-y divide-[var(--line)] border-t-2 bg-[var(--bg-surface)]"
          >
            {items.map((item) => {
              const commName = item.communityName ?? ''
              const href =
                commName && item.postId
                  ? `/c/${encodeURIComponent(commName)}/p/${encodeURIComponent(item.postId)}`
                  : '#'

              return (
                <div key={item.postId} data-testid="search-result-item" className="cv-auto">
                  <Link
                    to={href}
                    onPointerEnter={() => {
                      if (href !== '#') {
                        prefetchRoutePath(href)
                      }
                    }}
                    className="group flex items-start justify-between gap-4 py-4"
                  >
                    <div className="min-w-0 flex-1 space-y-2">
                      <div className="flex flex-wrap items-center gap-2 font-mono text-[11px] text-muted-foreground">
                        {commName && (
                          <span className="inline-flex items-center gap-1.5 font-semibold text-foreground">
                            {commName}
                          </span>
                        )}
                        {item.authorNickname && (
                          <span className="text-secondary-foreground">{item.authorNickname}</span>
                        )}
                        <span className="tabular-nums">{relativeTime(item.createdAt)}</span>
                      </div>

                      <h2 className="font-display text-base font-bold leading-snug text-foreground transition-colors group-hover:text-primary">
                        <HighlightedText text={item.titleHighlight || item.title} />
                      </h2>

                      {item.bodySnippet && (
                        <p className="line-clamp-2 font-display text-[15px] leading-relaxed text-secondary-foreground">
                          <HighlightedText text={item.bodySnippet} stripMarkdown />
                        </p>
                      )}
                    </div>

                    <ArrowUpRight className="mt-1 h-4 w-4 shrink-0 text-muted-foreground transition-transform group-hover:translate-x-0.5 group-hover:-translate-y-0.5 group-hover:text-primary" />
                  </Link>
                </div>
              )
            })}
          </div>

          {search.hasNextPage && (
            <div className="pt-2 text-center">
              <Button
                variant="secondary"
                data-testid="search-load-more"
                disabled={search.isFetchingNextPage}
                onClick={() => void search.fetchNextPage()}
              >
                {search.isFetchingNextPage ? '加载更多中…' : '加载更多结果'}
              </Button>
            </div>
          )}
        </div>
      )}
    </div>
  )
}
