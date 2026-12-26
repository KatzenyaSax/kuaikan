import { Link } from 'react-router'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useRelatedPosts } from '@/features/search/api'
import { useCommunityList } from '@/features/community/api'
import { Avatar } from '@/shared/ui/avatar'

export function RelatedPosts({ postId }: { postId: string }) {
  const { data } = useRelatedPosts(postId)
  const communities = useCommunityList(null)
  const items = data?.filter((p) => p.communityName && p.postId).slice(0, 3)
  if (!items?.length) return null
  return (
    <section data-testid="related-posts">
      <div className="section-heading"><h2>相关讨论</h2></div>
      <div className="index-list">
        {items.map((item) => {
          const href = '/c/' + encodeURIComponent(item.communityName ?? '') + '/p/' + item.postId
          const community = communities.data?.items?.find((c) => c.id === item.communityId)
          return (
            <Link key={item.postId} to={href} data-testid="related-post-item"
              onPointerEnter={() => prefetchRoutePath(href)}>
              <Avatar name={item.communityName ?? ''} src={community?.avatarUrl} size="xs" />
              <b>{item.title}</b>
              <span className="max-w-20 truncate">{item.communityName}</span>
            </Link>
          )
        })}
      </div>
    </section>
  )
}
