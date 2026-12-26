import { Inside } from '@/features/rank/edition'
import { useMemo, useState } from 'react'
import { Link } from 'react-router'
import { ArrowRight, ExternalLink, LogIn, Users } from 'lucide-react'
import { useSession } from '@/features/auth/session'
import { useAuthorPosts, usePostsByAuthors } from '@/features/content/api'
import { PostFeed } from '@/features/content/post-feed'
import { useMyFollowing } from '@/features/social/api'
import { Avatar } from '@/shared/ui/avatar'
import { Button } from '@/shared/ui/button'
import { Card } from '@/shared/ui/card'
import { Empty } from '@/shared/ui/empty'
import { Skeleton } from '@/shared/ui/skeleton'
import { cn } from '@/shared/lib/cn'

export function FollowingPage() {
  const status = useSession((s) => s.status)
  const isAuth = status === 'authenticated'
  const [selectedUserId, setSelectedUserId] = useState<string | null>(null)

  const myFollowing = useMyFollowing(isAuth)
  const followingUsers = useMemo(() => myFollowing.data ?? [], [myFollowing.data])
  const allAuthorIds = useMemo(
    () => followingUsers.map((u) => u.userId).filter((id): id is string => Boolean(id)),
    [followingUsers],
  )

  const selectedUser = useMemo(
    () => followingUsers.find((u) => u.userId === selectedUserId) ?? null,
    [followingUsers, selectedUserId],
  )

  const allFeed = usePostsByAuthors(selectedUserId ? [] : allAuthorIds)
  const singleFeed = useAuthorPosts(selectedUserId ?? undefined)

  if (!isAuth) {
    return (
      <div data-testid="following-page" className="mx-auto max-w-2xl">
        <Empty
          testId="following-login-hint"
          title="关注动态"
          description="登录后，按时间浏览你关注的作者发布的帖子。"
          icon={<Users className="h-5 w-5" />}
          action={
            <Link
              to="/login?returnTo=%2Ffollowing"
              className="btn-signal inline-flex h-10 items-center gap-2 rounded-[2px] px-5 text-sm"
            >
              <LogIn className="h-4 w-4" />
              登录
            </Link>
          }
        />
        <Inside />
      </div>
    )
  }

  const allPosts = allFeed.data?.pages.flatMap((p) => p.items ?? []) ?? []
  const singlePosts = singleFeed.data?.pages.flatMap((p) => p.items ?? []) ?? []

  return (
    <div data-testid="following-page" className="mx-auto max-w-6xl space-y-6">
      <header className="space-y-1.5 border-b border-[var(--line)] pb-5">
        <span className="signal-kicker">
          <span className="h-2 w-2 bg-[var(--accent)]" />
          我的订阅
        </span>
        <h1 className="font-display text-3xl font-bold tracking-tight text-foreground sm:text-4xl">
          关注动态
        </h1>
      </header>

      {myFollowing.isError ? (
        <div data-testid="following-error">
          <Empty
            title="关注列表加载失败"
            description="请检查网络或稍后重试。"
            action={
              <Button variant="secondary" onClick={() => void myFollowing.refetch()}>
                重新加载
              </Button>
            }
          />
        </div>
      ) : (
        <div className="grid gap-5 lg:grid-cols-12">
          <aside data-testid="following-left" className="lg:col-span-4">
            <div className="sticky top-[4.5rem] border border-[var(--line-strong)] bg-[var(--bg-surface)]">
              <div className="flex items-center justify-between border-b border-[var(--line)] bg-[var(--bg-input)] px-4 py-2.5 font-mono text-[11px]">
                <span className="font-bold tracking-widest text-muted-foreground uppercase">
                  已关注
                </span>
                <span className="tabular-nums font-bold text-primary">
                  {String(followingUsers.length)} / 200
                </span>
              </div>

              {myFollowing.isPending ? (
                <div className="space-y-2 p-3">
                  {Array.from({ length: 4 }).map((_, i) => (
                    <Skeleton key={i} className="h-11 w-full" />
                  ))}
                </div>
              ) : (
                <div className="max-h-[64vh] divide-y divide-[var(--line)] overflow-y-auto overscroll-contain">
                  <button
                    type="button"
                    onClick={() => setSelectedUserId(null)}
                    className={cn(
                      'flex w-full cursor-pointer items-center justify-between px-4 py-3 text-left text-xs font-bold transition-colors',
                      selectedUserId === null
                        ? 'bg-[var(--accent)] text-[var(--accent-fg)]'
                        : 'text-secondary-foreground hover:bg-[var(--bg-surface-hover)] hover:text-foreground',
                    )}
                  >
                    <span>全部关注</span>
                    <span className="tabular-nums font-mono">{String(followingUsers.length)}</span>
                  </button>

                  {followingUsers.map((u) => {
                    const active = selectedUserId === u.userId
                    const nick = u.nickname || '已注销用户'
                    return (
                      <button
                        key={u.userId}
                        type="button"
                        data-testid="following-user-item"
                        onClick={() => setSelectedUserId(u.userId ?? null)}
                        className={cn(
                          'flex w-full cursor-pointer items-center gap-3 border-l-[3px] px-3.5 py-2.5 text-left transition-colors',
                          active
                            ? 'border-[var(--accent)] bg-[var(--bg-surface-hover)] text-foreground'
                            : 'border-transparent text-secondary-foreground hover:bg-[var(--bg-surface-hover)] hover:text-foreground',
                        )}
                      >
                        <Avatar name={nick} src={u.avatarUrl} size="sm" />
                        <span className="truncate text-sm font-semibold">{nick}</span>
                        {active && <ArrowRight className="ml-auto h-3.5 w-3.5 text-primary" />}
                      </button>
                    )
                  })}
                </div>
              )}
            </div>
          </aside>

          <section data-testid="following-right" className="space-y-4 lg:col-span-8">
            {followingUsers.length === 0 && !myFollowing.isPending ? (
              <Empty
                title="你还没有关注任何人"
                description="去首页或社群里浏览帖子，点击作者旁的「关注」按钮，即可把 ta 的动态收进这里。"
                action={
                  <Link
                    to="/"
                    className="btn-signal inline-flex h-10 items-center gap-2 rounded-[2px] px-5 text-sm"
                  >
                    去头版逛逛
                  </Link>
                }
              />
            ) : selectedUser ? (
              <div className="space-y-4">
                <Card
                  padding="sm"
                  data-testid="following-user-profile"
                  className="flex flex-wrap items-center justify-between gap-3"
                >
                  <div className="flex items-center gap-3">
                    <Avatar
                      name={selectedUser.nickname ?? '?'}
                      src={selectedUser.avatarUrl}
                      size="md"
                    />
                    <div>
                      <p className="font-display text-base font-bold text-foreground">
                        {selectedUser.nickname}
                      </p>
                      <p className="font-mono text-[11px] text-muted-foreground">
                        只看该作者
                      </p>
                    </div>
                  </div>
                  <Link
                    to={`/u/${encodeURIComponent(selectedUser.userId ?? '')}`}
                    data-testid="following-view-profile"
                    className="inline-flex items-center gap-1.5 border border-[var(--line-strong)] bg-[var(--bg-input)] px-3 py-1.5 font-mono text-xs font-semibold text-foreground transition-colors hover:border-[var(--accent)] hover:text-primary"
                  >
                    <span>查看 ta 的主页</span>
                    <ExternalLink className="h-3.5 w-3.5" />
                  </Link>
                </Card>

                {singleFeed.isError ? (
                  <div data-testid="following-error">
                    <Empty title="帖子加载失败" description="请稍后重试。" />
                  </div>
                ) : (
                  <>
                    <PostFeed
                      posts={singlePosts}
                      isPending={singleFeed.isPending}
                      testId="following-author-posts"
                      emptyTitle="ta 还没有发过帖子"
                      knownAuthors={[selectedUser]}
                    />
                    {singleFeed.hasNextPage && (
                      <div className="text-center">
                        <Button
                          variant="secondary"
                          disabled={singleFeed.isFetchingNextPage}
                          onClick={() => void singleFeed.fetchNextPage()}
                        >
                          {singleFeed.isFetchingNextPage ? '加载中…' : '加载更多'}
                        </Button>
                      </div>
                    )}
                  </>
                )}
              </div>
            ) : allFeed.isError ? (
              <div data-testid="following-error">
                <Empty title="关注动态加载失败" description="请稍后重试。" />
              </div>
            ) : (
              <div className="space-y-4">
                <PostFeed
                  posts={allPosts}
                  isPending={allFeed.isPending}
                  testId="following-posts"
                  emptyTitle="关注的作者们最近还没有发帖"
                  knownAuthors={followingUsers}
                />
                {allFeed.hasNextPage && (
                  <div className="text-center">
                    <Button
                      variant="secondary"
                      disabled={allFeed.isFetchingNextPage}
                      onClick={() => void allFeed.fetchNextPage()}
                    >
                      {allFeed.isFetchingNextPage ? '加载中…' : '加载更多动态'}
                    </Button>
                  </div>
                )}
              </div>
            )}
          </section>
        </div>
      )}
    </div>
  )
}
