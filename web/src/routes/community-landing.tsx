import { Suspense, lazy, useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { useQueryClient } from '@tanstack/react-query'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useSession } from '@/features/auth/session'
import { prefetchCommunityDetail, useCommunityList, useMyCommunities } from '@/features/community/api'
import { Avatar } from '@/shared/ui/avatar'
import { Button } from '@/shared/ui/button'
import { Input } from '@/shared/ui/field'
import { Empty } from '@/shared/ui/empty'
import { Skeleton } from '@/shared/ui/skeleton'

const CreateCommunityDialog = lazy(() =>
  import('@/features/community/create-community-dialog').then((m) => ({
    default: m.CreateCommunityDialog,
  })),
)

export function CommunityLanding() {
  const queryClient = useQueryClient()
  const isAuth = useSession((s) => s.status === 'authenticated')
  const [params, setParams] = useSearchParams()
  const [filter, setFilter] = useState('')
  const [cursor, setCursor] = useState<string | null>(null)
  const all = useCommunityList(cursor)
  const mine = useMyCommunities(isAuth)
  const joined = mine.data?.items ?? []
  const items = (all.data?.items ?? []).filter((c) =>
    [c.name, c.description].some((s) => s?.toLowerCase().includes(filter.trim().toLowerCase())),
  )
  return (
    <div className="reading-width">
      <header className="page-heading">
        <h1>社群目录</h1>
        <div className="flex max-w-full items-center gap-2">
          <Input type="search" value={filter} onChange={(e) => setFilter(e.target.value)}
            placeholder="筛选本页社群" aria-label="筛选社群" className="h-9 min-w-0" />
          {isAuth && <Button data-testid="btn-new-community" onClick={() => setParams({ create: '1' })}>
            创建社群
          </Button>}
        </div>
      </header>
      {isAuth && joined.length > 0 && !filter && (
        <nav className="joined-list"><strong>我已加入</strong>
          {joined.map((c) => <Link key={c.id} to={'/c/' + encodeURIComponent(c.name ?? '')}>{c.name}</Link>)}
        </nav>
      )}
      {all.isPending ? <Skeleton className="h-60" /> : all.isError ? (
        <Empty title="社群加载失败" action={<Button onClick={() => void all.refetch()}>重试</Button>} />
      ) : !items.length ? <Empty title="没有匹配的社群" /> : (
        <div className="directory">
          {items.map((c) => {
            const name = c.name ?? ''
            const to = '/c/' + encodeURIComponent(name)
            return (
              <Link key={c.id} to={to} onPointerEnter={() => {
                prefetchRoutePath(to)
                prefetchCommunityDetail(queryClient, name)
              }}>
                <Avatar name={name} src={c.avatarUrl} size="sm" />
                <div><h2>{name}</h2><p>{c.description}</p></div>
                <span>{c.memberCount} 人</span>
              </Link>
            )
          })}
        </div>
      )}
      <div className="mt-4 flex gap-3">
        {cursor && <Button variant="outline" onClick={() => setCursor(null)}>返回首页</Button>}
        {all.data?.nextCursor && <Button onClick={() => setCursor(all.data?.nextCursor ?? null)}>下一页</Button>}
      </div>
      {isAuth && params.get('create') === '1' && (
        <Suspense fallback={null}>
          <CreateCommunityDialog open onClose={() => setParams({}, { replace: true })} />
        </Suspense>
      )}
    </div>
  )
}
