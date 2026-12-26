import { useState } from 'react'
import { Link, useParams } from 'react-router'
import {
  Crown,
  History,
  LogIn,
  LogOut,
  Megaphone,
  PenLine,
  Settings,
  ShieldAlert,
  UserPlus,
  Users,
} from 'lucide-react'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useSession } from '@/features/auth/session'
import {
  useCommunityDetail,
  useMembership,
  useMyCommunityStatus,
} from '@/features/community/api'
import { pickAuthor, useUserSummaries } from '@/features/content/api'
import { ApiError } from '@/shared/api/api-error'
import { Avatar } from '@/shared/ui/avatar'
import { Button } from '@/shared/ui/button'
import { Card } from '@/shared/ui/card'
import { Empty } from '@/shared/ui/empty'
import { Pill } from '@/shared/ui/pill'
import { Skeleton } from '@/shared/ui/skeleton'
import { absoluteDate, absoluteDateTime } from '@/shared/lib/time'

export function CommunityOverview() {
  const { name } = useParams()
  const communityName = name ?? ''
  const status = useSession((s) => s.status)
  const isAuth = status === 'authenticated'

  const detail = useCommunityDetail(communityName)
  const myStatus = useMyCommunityStatus(communityName, isAuth)
  const membership = useMembership()
  const [memError, setMemError] = useState<string | null>(null)

  const ownerId = detail.data?.ownerId
  const { data: ownerSummaries } = useUserSummaries([ownerId])
  const owner = pickAuthor(ownerSummaries, ownerId)

  if (detail.isPending) {
    return (
      <div className="space-y-4">
        <Skeleton className="h-56 w-full" />
        <Skeleton className="h-24 w-full" />
      </div>
    )
  }

  if (detail.isError || !detail.data) {
    return (
      <Empty
        testId="community-error"
        title="社群不存在或暂时无法加载"
        description={
          detail.error instanceof ApiError
            ? detail.error.message
            : '请检查社群名称是否正确，或返回首页浏览全部社群。'
        }
        action={
          <Link
            to="/"
            className="btn-signal inline-flex h-10 items-center px-5 text-sm"
          >
            返回头版
          </Link>
        }
      />
    )
  }

  const c = detail.data
  const joined = Boolean(myStatus.data?.joined)
  const isAdmin = Boolean(myStatus.data?.admin)
  const isBanned = Boolean(myStatus.data?.banned)
  const memPending = membership.join.isPending || membership.leave.isPending
  const slug = encodeURIComponent(c.name ?? communityName)

  const handleToggleMembership = (join: boolean) => {
    setMemError(null)
    const mutation = join ? membership.join : membership.leave
    mutation.mutate(c.name ?? communityName, {
      onError: (err) => {
        setMemError(err instanceof ApiError ? err.message : '操作失败，请稍后再试')
      },
    })
  }

  return (
    <div data-testid="community-page" className="space-y-5">
      <Card padding="none">
        <div className="kicker pt-3">
          社群档案
          {c.createdAt && <span>创立于 {absoluteDate(c.createdAt)}</span>}
        </div>
        <div className="py-4">
          <div className="flex flex-wrap items-end justify-between gap-4">
            <div className="flex items-center gap-4">
              <Avatar
                name={c.name ?? communityName}
                src={c.avatarUrl}
                size="lg"
              />
              <div className="min-w-0">
                <h1
                  data-testid="community-name"
                  className="font-display text-2xl font-bold tracking-tight text-foreground sm:text-3xl"
                >
                  {c.name}
                </h1>
                <div className="mt-1 flex flex-wrap items-center gap-3 font-mono text-xs text-muted-foreground">
                  <span className="tabular-nums inline-flex items-center gap-1.5 font-semibold text-secondary-foreground">
                    <Users className="h-3.5 w-3.5 text-primary" />
                    {String(c.memberCount ?? 0)} 位成员
                  </span>
                </div>
              </div>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              {!isAuth ? (
                <Link
                  to={`/login?returnTo=${encodeURIComponent(`/c/${c.name ?? communityName}`)}`}
                  data-testid="link-login-to-join"
                  className="btn-signal inline-flex h-9 items-center gap-1.5 rounded-[2px] px-4 text-xs sm:text-sm"
                >
                  <LogIn className="h-3.5 w-3.5" />
                  登录加入
                </Link>
              ) : joined ? (
                <>
                  {!isBanned && (
                    <Link
                      to={`/c/${slug}/new`}
                      data-testid="link-new-post"
                      onPointerEnter={() => prefetchRoutePath(`/c/${slug}/new`)}
                      className="btn-signal inline-flex h-9 items-center gap-1.5 rounded-[2px] px-4 text-xs sm:text-sm"
                    >
                      <PenLine className="h-3.5 w-3.5" />
                      发布新帖
                    </Link>
                  )}
                  {!isAdmin && (
                    <Button
                      variant="secondary"
                      data-testid="btn-leave-community"
                      disabled={memPending}
                      onClick={() => handleToggleMembership(false)}
                    >
                      <LogOut className="h-3.5 w-3.5" />
                      退出社群
                    </Button>
                  )}
                </>
              ) : (
                <Button
                  data-testid="btn-join-community"
                  disabled={memPending}
                  onClick={() => handleToggleMembership(true)}
                >
                  <UserPlus className="h-3.5 w-3.5" />
                  {memPending ? '加入中…' : '加入社群'}
                </Button>
              )}

              <Link
                to={`/c/${slug}/history`}
                data-testid="community-history-link"
                onPointerEnter={() => prefetchRoutePath(`/c/${slug}/history`)}
                className="inline-flex h-9 items-center gap-1.5 rounded-[2px] border border-[var(--line-strong)] bg-[var(--bg-input)] px-3 text-xs font-semibold text-secondary-foreground transition-colors hover:border-[var(--accent)] hover:text-foreground"
              >
                <History className="h-3.5 w-3.5 text-primary" />
                社群历史
              </Link>

              {isAdmin && (
                <Link
                  to={`/c/${slug}/manage`}
                  data-testid="community-manage-link"
                  onPointerEnter={() => prefetchRoutePath(`/c/${slug}/manage`)}
                  className="inline-flex h-9 items-center gap-1.5 rounded-[2px] border border-warning/50 bg-[var(--color-warning-soft)] px-3 text-xs font-semibold text-warning transition-colors hover:bg-warning hover:text-white"
                >
                  <Settings className="h-3.5 w-3.5" />
                  管理社群
                </Link>
              )}
            </div>
          </div>

          <p
            data-testid="community-desc"
            className="mt-4 font-display text-[15px] leading-relaxed text-secondary-foreground"
          >
            {c.description || '加入社群后，可以发帖和参与评论。'}
          </p>

          {ownerId && (
            <div
              data-testid="community-admin"
              className="mt-5 flex flex-wrap items-center justify-between gap-3 border border-[var(--line)] bg-[var(--bg-input)] px-4 py-2.5"
            >
              <div className="flex items-center gap-2.5">
                <Pill tone="warning">
                  <Crown className="h-3 w-3" />
                  管理员
                </Pill>
                <Link
                  to={`/u/${encodeURIComponent(ownerId)}`}
                  data-testid="community-admin-link"
                  className="inline-flex items-center gap-2 text-sm font-semibold text-foreground transition-colors hover:text-primary"
                >
                  <Avatar name={owner?.nickname ?? '管理员'} src={owner?.avatarUrl} size="xs" />
                  <span>{owner?.nickname ?? `用户 #${ownerId.slice(-4)}`}</span>
                </Link>
              </div>
            </div>
          )}

          {memError && (
            <p
              data-testid="membership-error"
              className="mt-4 border border-danger/45 bg-[var(--color-danger-soft)] px-3.5 py-2.5 text-xs font-medium text-danger"
            >
              {memError}
            </p>
          )}
        </div>
      </Card>

      {isBanned && (
        <div
          data-testid="community-banned-banner"
          className="flex items-start gap-3 border border-danger/50 border-l-[3px] border-l-danger bg-[var(--color-danger-soft)] p-5 text-danger"
        >
          <ShieldAlert className="mt-0.5 h-5 w-5 shrink-0" />
          <div className="space-y-1 text-sm">
            <p className="font-bold">你当前已被该社群封禁，无法发帖、评论或重新加入</p>
            {myStatus.data?.banReason && (
              <p className="text-xs opacity-90">封禁原因：{myStatus.data.banReason}</p>
            )}
            <p className="font-mono text-xs opacity-85">
              {myStatus.data?.bannedUntil
                ? `解封时间：${absoluteDateTime(myStatus.data.bannedUntil)}`
                : '封禁时长：永久封禁'}
            </p>
          </div>
        </div>
      )}

      {c.announcement && (
        <Card
          padding="md"
          data-testid="community-announcement"
          className="border-l-[3px]"
          style={{ borderLeftColor: 'var(--ink)' }}
        >
          <div className="flex items-start gap-3">
            <span
              className="flex h-8 w-8 shrink-0 items-center justify-center"
              style={{ backgroundColor: 'var(--ink)', color: 'var(--paper)' }}
            >
              <Megaphone className="h-4 w-4" />
            </span>
            <div className="min-w-0 flex-1 space-y-1.5">
              <p className="font-mono text-[11px] font-bold tracking-widest text-primary uppercase">
                社群公告
              </p>
              <p className="whitespace-pre-wrap text-sm leading-relaxed text-foreground">
                {c.announcement}
              </p>
            </div>
          </div>
        </Card>
      )}
    </div>
  )
}
