import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import type { OkData, RequestBody } from '@/shared/api/typed'

export type InteractionTargetType = 'post' | 'comment'
export type InteractionState = OkData<'interactionStates'>[number]
export type TargetBody = Omit<RequestBody<'likeTarget'>, 'targetType'> & {
  targetType: InteractionTargetType
}

/** 「我的收藏」列表项：只有帖子 id 与收藏时间（帖子摘要由 content 的 batch 补） */
export type FavoriteItem = NonNullable<OkData<'listMyFavorites'>['items']>[number]

export type FavoritesPage = OkData<'listMyFavorites'>

const BASE = '/api/interaction'

/**
 * 批量查"我对这些目标是什么状态"。登录后才调，游客直接跳过。
 *
 * 一次带上整页的目标：一屏帖子 + 几十条评论只发一次请求。
 * 这是 interaction 的 states 接口存在的全部理由。
 */
export function useInteractionStates(targets: string[], enabled: boolean) {
  const unique = [...new Set(targets)].sort()
  return useQuery({
    queryKey: ['interaction', 'states', unique.join(',')],
    queryFn: () =>
      api.get<InteractionState[]>(
        `${BASE}/states?targets=${unique.map(encodeURIComponent).join(',')}`,
      ),
    enabled: enabled && unique.length > 0,
  })
}

/**
 * 我的收藏（P5.5.3）。**需要登录**，只查得到自己的。
 *
 * 游标分页 + `useInfiniteQuery`：手写"游标数组 + 多 query"会让加载更多变成替换
 * ——这个 bug P2.4 踩过一次（HTTP 层看不出，只有浏览器验收能看见）。
 *
 * 只拿 `(postId, createdAt)`：帖子标题/社群/作者由页面调 `useBatchPosts` 补齐
 * （ADR 0005，interaction 不跨库）。batch 里缺席的 postId = 该帖子已被删除。
 */
export function useMyFavorites(enabled: boolean) {
  return useInfiniteQuery({
    queryKey: ['my-favorites'],
    queryFn: ({ pageParam }) =>
      api.get<FavoritesPage>(
        `${BASE}/favorites?limit=20` +
          (pageParam ? `&cursor=${encodeURIComponent(pageParam)}` : ''),
      ),
    initialPageParam: '',
    // nextCursor 为 null 表示没有下一页；undefined 让 infiniteQuery 停下
    getNextPageParam: (last) => last.nextCursor ?? undefined,
    enabled,
  })
}

// 取消操作使用查询参数，避免中间代理丢弃 DELETE 请求体。
function toggleInteraction(path: 'likes' | 'favorites', currentlyActive: boolean, body: TargetBody) {
  const url = `${BASE}/${path}`
  if (!currentlyActive) return api.post<void>(url, body)
  const query = new URLSearchParams({ targetType: body.targetType, targetId: body.targetId })
  return api.del<void>(`${url}?${query.toString()}`)
}

// 个人状态立即生效，总数由 MQ 异步更新，两秒后再拉一次。
function useRefreshInteraction() {
  const client = useQueryClient()
  return (kind: 'likes' | 'favorites') => {
    void client.invalidateQueries({ queryKey: ['interaction', 'states'] })
    const refreshCounts = () => {
      void client.invalidateQueries({ queryKey: ['post'] })
      if (kind === 'likes') {
        void client.invalidateQueries({ queryKey: ['comments'] })
        void client.invalidateQueries({ queryKey: ['replies'] })
      }
    }
    refreshCounts()
    if (kind === 'favorites') void client.invalidateQueries({ queryKey: ['my-favorites'] })
    window.setTimeout(refreshCounts, 2000)
  }
}

export function useToggleLike() {
  const refresh = useRefreshInteraction()
  return useMutation({
    mutationFn: ({ liked, body }: { liked: boolean; body: TargetBody }) => toggleInteraction('likes', liked, body),
    onSuccess: () => refresh('likes'),
  })
}

export function useToggleFavorite() {
  const refresh = useRefreshInteraction()
  return useMutation({
    mutationFn: ({ favorited, body }: { favorited: boolean; body: TargetBody }) =>
      toggleInteraction('favorites', favorited, body),
    onSuccess: () => refresh('favorites'),
  })
}
