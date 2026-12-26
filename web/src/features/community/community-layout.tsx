import { useMemo } from 'react'
import { Link, Outlet, useParams } from 'react-router'
import { useQueryClient } from '@tanstack/react-query'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useCommunityDetail } from '@/features/community/api'
import type { CommunityPage } from '@/features/community/api'
import { CommunitySwitcher } from '@/features/community/community-switcher'
import { PostList } from '@/features/content/post-list'
import { cn } from '@/shared/lib/cn'

export function CommunityLayout() {
  const queryClient = useQueryClient()
  const { name, postId } = useParams()
  const communityName = name ?? ''
  const detail = useCommunityDetail(communityName)
  const seededId = useMemo(() => {
    const target = communityName.trim().toLowerCase()
    if (!target) return undefined
    const sources = [
      queryClient.getQueryData<CommunityPage>(['community', 'list', null]),
      queryClient.getQueryData<CommunityPage>(['community', 'mine']),
    ]
    for (const page of sources) {
      const hit = page?.items?.find((c) => c.name?.trim().toLowerCase() === target)
      if (hit?.id) return hit.id
    }
    return undefined
  }, [communityName, queryClient])
  const resolvedCommunityId = detail.data?.id ?? seededId
  const viewingPost = Boolean(postId)
  const newPostHref = `/c/${encodeURIComponent(communityName)}/new`

  return (
    <div className={cn('community-spread', viewingPost && 'reading-post')}>
      <aside data-testid="left-pane">
        <div className="section-heading">
          {viewingPost ? (
            <Link to={'/c/' + encodeURIComponent(communityName)}>{detail.data?.name ?? communityName}</Link>
          ) : <h2>社群帖子</h2>}
          <div className="flex items-center gap-2">
            <CommunitySwitcher currentName={communityName} />
            <Link to={newPostHref} onPointerEnter={() => prefetchRoutePath(newPostHref)}
              className="ink-button px-3 py-2 text-xs">发帖</Link>
          </div>
        </div>
        {resolvedCommunityId && <PostList communityId={resolvedCommunityId} communityName={communityName} />}
      </aside>
      <section data-testid="right-pane" className="min-w-0">
        <Outlet />
      </section>
    </div>
  )
}
