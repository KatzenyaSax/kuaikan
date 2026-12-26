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

/**
 * 点赞 / 取消。
 *
 * 状态是**同步**的（interaction 直接写事实入库，响应就代表最新状态），
 * 但**计数是异步**的（要等 content 消费事件投影，允许滞后 ≤5s）。
 *
 * 所以这里做两件事：
 *   1. 立即失效 states —— 按钮马上变成正确状态
 *   2. 2 秒后再失效一次详情/评论 —— 那时计数已经被投影过来了
 *      （只失效一次的话，立刻刷新拿到的是旧计数，会看着"点了没反应"）
 */
export function useToggleLike() {
  const queryClient = useQueryClient()
  return useMutation({
    // 取消用 query 参数：DELETE 带 body 在链路上不保证被转发
    mutationFn: ({ liked, body }: { liked: boolean; body: TargetBody }) =>
      liked
        ? api.del<void>(
            `${BASE}/likes?targetType=${encodeURIComponent(body.targetType)}&targetId=${encodeURIComponent(body.targetId)}`,
          )
        : api.post<void>(`${BASE}/likes`, body),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['interaction', 'states'] })
      void queryClient.invalidateQueries({ queryKey: ['post'] })
      void queryClient.invalidateQueries({ queryKey: ['comments'] })
      void queryClient.invalidateQueries({ queryKey: ['replies'] })
      window.setTimeout(() => {
        void queryClient.invalidateQueries({ queryKey: ['post'] })
        void queryClient.invalidateQueries({ queryKey: ['comments'] })
        void queryClient.invalidateQueries({ queryKey: ['replies'] })
      }, 2000)
    },
  })
}

/** 收藏 / 取消。只有帖子可以收藏 */
export function useToggleFavorite() {
  const queryClient = useQueryClient()
  return useMutation({
    mutationFn: ({ favorited, body }: { favorited: boolean; body: TargetBody }) =>
      favorited
        ? api.del<void>(
            `${BASE}/favorites?targetType=${encodeURIComponent(body.targetType)}&targetId=${encodeURIComponent(body.targetId)}`,
          )
        : api.post<void>(`${BASE}/favorites`, body),
    onSuccess: () => {
      void queryClient.invalidateQueries({ queryKey: ['interaction', 'states'] })
      void queryClient.invalidateQueries({ queryKey: ['post'] })
      // 「我的收藏」列表：取消收藏后那一行必须消失，收藏后（比如在详情页点了收藏）
      // 再回 /me 也要看得见
      void queryClient.invalidateQueries({ queryKey: ['my-favorites'] })
      window.setTimeout(() => {
        void queryClient.invalidateQueries({ queryKey: ['post'] })
      }, 2000)
    },
  })
}
