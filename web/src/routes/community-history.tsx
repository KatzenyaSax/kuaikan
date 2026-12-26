import { useMemo, useState } from 'react'
import { Link, useParams } from 'react-router'
import {
  ArrowLeft,
  Crown,
  Edit3,
  History,
  ShieldBan,
  ShieldCheck,
  Sparkles,
  UserCheck,
} from 'lucide-react'
import {
  useCommunityAdminHistory,
  useCommunityDetail,
  useCommunityHistory,
} from '@/features/community/api'
import type { HistoryCategory } from '@/features/community/api'
import { useUserSummaries } from '@/features/content/api'
import type { UserSummary } from '@/features/content/api'
import { Avatar } from '@/shared/ui/avatar'
import { Button } from '@/shared/ui/button'
import { Card } from '@/shared/ui/card'
import { Empty } from '@/shared/ui/empty'
import { Pill } from '@/shared/ui/pill'
import { Segmented } from '@/shared/ui/segmented'
import { Skeleton } from '@/shared/ui/skeleton'
import { absoluteDate, absoluteDateTime } from '@/shared/lib/time'

const EVENT_META: Record<
  string,
  { label: string; color: string; icon: typeof Sparkles }
> = {
  COMMUNITY_CREATED: { label: '社群创立', color: 'var(--ink)', icon: Sparkles },
  ADMIN_TRANSFERRED: { label: '管理员交接', color: 'var(--ink)', icon: Crown },
  INFO_UPDATED: { label: '信息更新', color: 'var(--ink)', icon: Edit3 },
  MEMBER_BANNED: { label: '成员封禁', color: 'var(--ink)', icon: ShieldBan },
  MEMBER_UNBANNED: { label: '解除封禁', color: 'var(--ink)', icon: ShieldCheck },
}

export function CommunityHistoryPage() {
  const { name } = useParams()
  const communityName = name ?? ''
  const [category, setCategory] = useState<HistoryCategory>('all')

  const detail = useCommunityDetail(communityName)
  const adminHistory = useCommunityAdminHistory(communityName)
  const history = useCommunityHistory(communityName, category)

  const terms = useMemo(() => adminHistory.data?.items ?? [], [adminHistory.data])
  const events = useMemo(
    () => history.data?.pages.flatMap((p) => p.items ?? []) ?? [],
    [history.data],
  )

  const allUserIds = useMemo(() => {
    const ids: Array<string | undefined> = []
    for (const t of terms) ids.push(t.userId)
    for (const e of events) {
      ids.push(e.operatorId)
      ids.push(e.targetUserId)
    }
    return ids
  }, [terms, events])

  const { data: users } = useUserSummaries(allUserIds)
  const userById = useMemo(() => {
    const map = new Map<string, UserSummary>()
    for (const u of users ?? []) {
      if (u.userId) map.set(u.userId, u)
    }
    return map
  }, [users])

  return (
    <div data-testid="community-history-page" className="mx-auto max-w-4xl space-y-8">
      <header className="space-y-4 border-b border-[var(--line)] pb-5">
        <Link
          to={`/c/${encodeURIComponent(communityName)}`}
          data-testid="history-back-link"
          className="inline-flex items-center gap-1.5 border border-[var(--line-strong)] bg-[var(--bg-surface)] px-3 py-1.5 font-mono text-xs font-semibold text-secondary-foreground transition-colors hover:border-[var(--accent)] hover:text-foreground"
        >
          <ArrowLeft className="h-3.5 w-3.5 text-primary" />
          返回「{detail.data?.name ?? communityName}」
        </Link>

        <div className="space-y-1">
          <span className="signal-kicker">
            社群档案
          </span>
          <h1
            data-testid="history-title"
            className="font-display text-2xl font-bold tracking-tight text-foreground sm:text-3xl"
          >
            {detail.data?.name ?? communityName} · 社群编年史
          </h1>
        </div>
      </header>

      {/* 历代管理员脉络 */}
      <section data-testid="admin-history-section" className="space-y-3">
        <div className="flex items-center gap-2">
          <Crown className="h-4 w-4 text-warning" />
          <h2 className="font-mono text-xs font-bold tracking-widest text-foreground uppercase">
            历任管理员
          </h2>
        </div>

        {adminHistory.isPending ? (
          <div className="hairline-grid sm:grid-cols-2 lg:grid-cols-3">
            {Array.from({ length: 3 }).map((_, i) => (
              <div key={i} className="bg-[var(--bg-surface)] p-4">
                <Skeleton className="h-20 w-full" />
              </div>
            ))}
          </div>
        ) : terms.length === 0 ? (
          <Card padding="sm">
            <p className="text-xs text-muted-foreground">暂无管理员交接记录。</p>
          </Card>
        ) : (
          <div className="grid border-t border-l border-[var(--line)] sm:grid-cols-2 lg:grid-cols-3">
            {terms.map((t, idx) => {
              const u = t.userId ? userById.get(t.userId) : undefined
              const nick = u?.nickname ?? (t.userId ? `用户 #${t.userId.slice(-4)}` : '已注销用户')
              return (
                <div
                  key={`${String(t.term)}-${t.userId ?? String(idx)}`}
                  data-testid="admin-term-item"
                  className="border-r border-b border-[var(--line)] bg-[var(--bg-surface)] p-4"
                  style={t.current ? { borderTop: '2px solid var(--color-warning)' } : undefined}
                >
                  <div className="flex items-center justify-between gap-2">
                    <span className="tabular-nums border border-[var(--line-strong)] bg-[var(--bg-input)] px-2 py-0.5 font-mono text-[10px] font-bold text-secondary-foreground">
                      第 {String(t.term ?? idx + 1)} 任
                    </span>
                    {t.current && (
                      <Pill tone="warning" data-testid="admin-term-current">
                        <Crown className="h-3 w-3" />
                        现任
                      </Pill>
                    )}
                  </div>

                  <div className="mt-3 flex items-center gap-2.5">
                    <Avatar name={nick} src={u?.avatarUrl} size="sm" />
                    <div className="min-w-0">
                      {t.userId ? (
                        <Link
                          to={`/u/${encodeURIComponent(t.userId)}`}
                          data-testid="admin-term-user"
                          className="block truncate text-sm font-bold text-foreground hover:text-primary"
                        >
                          {nick}
                        </Link>
                      ) : (
                        <span
                          data-testid="admin-term-user"
                          className="block truncate text-sm font-bold text-foreground"
                        >
                          {nick}
                        </span>
                      )}
                      <p className="tabular-nums font-mono text-[10px] text-muted-foreground">
                        {absoluteDate(t.startedAt)} — {t.endedAt ? absoluteDate(t.endedAt) : '至今'}
                      </p>
                    </div>
                  </div>
                </div>
              )
            })}
          </div>
        )}
      </section>

      {/* 事件编年史时间轴 */}
      <section className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-[var(--line)] pb-3">
          <h2 className="font-mono text-xs font-bold tracking-widest text-foreground uppercase">
            大事记
          </h2>
          <Segmented
            size="sm"
            value={category}
            onChange={setCategory}
            options={[
              { value: 'all', label: '全部', testId: 'history-filter-all' },
              { value: 'milestone', label: '大事记', testId: 'history-filter-milestone' },
              { value: 'moderation', label: '治理记录', testId: 'history-filter-moderation' },
            ]}
          />
        </div>

        {history.isPending ? (
          <div className="space-y-2.5">
            {Array.from({ length: 4 }).map((_, i) => (
              <Skeleton key={i} className="h-24 w-full" />
            ))}
          </div>
        ) : history.isError ? (
          <Empty testId="history-error" title="社群历史加载失败" description="请稍后重试。" />
        ) : events.length === 0 ? (
          <Empty
            testId="history-empty"
            title="该分类下暂无历史记录"
            description="社群的每一次重大变更与治理动作都会永久记录在此。"
            icon={<History className="h-5 w-5" />}
          />
        ) : (
          <div data-testid="community-history-list" className="relative pl-7">
            <div
              aria-hidden="true"
              className="absolute top-2 bottom-2 left-2.5 w-px bg-[var(--line-strong)]"
            />

            <div className="space-y-3">
              {events.map((ev, idx) => {
                const meta = EVENT_META[ev.eventType ?? ''] ?? {
                  label: ev.eventType ?? '事件',
                  color: 'var(--ink)',
                  icon: UserCheck,
                }
                const Icon = meta.icon
                const operator = ev.operatorId ? userById.get(ev.operatorId) : undefined
                const target = ev.targetUserId ? userById.get(ev.targetUserId) : undefined

                return (
                  <div
                    key={ev.id ?? String(idx)}
                    data-testid="history-item"
                    className="cv-auto relative"
                  >
                    <span
                      className="absolute top-4 -left-[27px] flex h-5 w-5 items-center justify-center text-white ring-4 ring-[var(--bg-canvas)]"
                      style={{ backgroundColor: meta.color }}
                    >
                      <Icon className="h-3 w-3" />
                    </span>

                    <Card padding="sm">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <span
                          data-testid="history-event-type"
                          className="inline-flex items-center px-2 py-0.5 font-mono text-[11px] font-bold text-white"
                          style={{ backgroundColor: meta.color }}
                        >
                          {meta.label}
                        </span>
                        <span className="tabular-nums font-mono text-[11px] text-muted-foreground">
                          {absoluteDateTime(ev.createdAt)}
                        </span>
                      </div>

                      {ev.detail && (
                        <p
                          data-testid="history-detail"
                          className="mt-2.5 text-sm leading-relaxed text-foreground"
                        >
                          {ev.detail}
                        </p>
                      )}

                      <div className="mt-2.5 flex flex-wrap items-center gap-x-4 gap-y-1 font-mono text-xs text-muted-foreground">
                        {ev.operatorId && (
                          <span data-testid="history-operator" className="inline-flex items-center gap-1">
                            <span>操作人：</span>
                            <Link
                              to={`/u/${encodeURIComponent(ev.operatorId)}`}
                              className="font-semibold text-secondary-foreground hover:text-primary"
                            >
                              {operator?.nickname ?? `用户 #${ev.operatorId.slice(-4)}`}
                            </Link>
                          </span>
                        )}
                        {ev.targetUserId && (
                          <span data-testid="history-target" className="inline-flex items-center gap-1">
                            <span>涉及成员：</span>
                            <Link
                              to={`/u/${encodeURIComponent(ev.targetUserId)}`}
                              className="font-semibold text-secondary-foreground hover:text-primary"
                            >
                              {target?.nickname ?? `用户 #${ev.targetUserId.slice(-4)}`}
                            </Link>
                          </span>
                        )}
                      </div>
                    </Card>
                  </div>
                )
              })}
            </div>
          </div>
        )}

        {history.hasNextPage && (
          <div className="pt-2 text-center">
            <Button
              variant="secondary"
              data-testid="btn-load-more-history"
              disabled={history.isFetchingNextPage}
              onClick={() => void history.fetchNextPage()}
            >
              {history.isFetchingNextPage ? '加载中…' : '加载更早记录'}
            </Button>
          </div>
        )}
      </section>
    </div>
  )
}
