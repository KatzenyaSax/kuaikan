/**
 * 路由级代码分割与悬停预加载注册表。
 *
 * router.tsx 与导航链接共享同一组 loader，确保：
 * - 首屏只加载 RootLayout + HomePage；
 * - 鼠标悬停或键盘聚焦导航 / 帖子 / 社群链接时，提前并行拉取对应 JS chunk；
 * - 严格尊重浏览器省流量模式（navigator.connection.saveData）；
 * - 幂等记忆，同一路由 chunk 整个会话仅触发一次预加载。
 */

export const routeLoaders = {
  following: () => import('@/routes/following'),
  communityLanding: () => import('@/routes/community-landing'),
  hot: () => import('@/routes/hot'),
  search: () => import('@/routes/search'),
  communityLayout: () => import('@/features/community/community-layout'),
  communityOverview: () => import('@/features/community/community-overview'),
  communityHistory: () => import('@/routes/community-history'),
  communityManage: () => import('@/routes/community-manage'),
  newPost: () => import('@/routes/new-post'),
  post: () => import('@/routes/post'),
  register: () => import('@/routes/register'),
  login: () => import('@/routes/login'),
  me: () => import('@/routes/me'),
  userProfile: () => import('@/routes/user-profile'),
  test: () => import('@/routes/test'),
  notFound: () => import('@/routes/not-found'),
} as const

export type RouteLoaderKey = keyof typeof routeLoaders

const prefetched = new Set<RouteLoaderKey>()

function shouldSaveData(): boolean {
  if (typeof navigator === 'undefined') return false
  const conn = (navigator as Navigator & { connection?: { saveData?: boolean } }).connection
  return Boolean(conn?.saveData)
}

export function prefetchChunk(...keys: RouteLoaderKey[]): void {
  if (shouldSaveData()) return
  for (const key of keys) {
    if (prefetched.has(key)) continue
    prefetched.add(key)
    void routeLoaders[key]().catch(() => {
      prefetched.delete(key)
    })
  }
}

/** 按路径自动匹配需要预热的路由 chunk 组合 */
export function prefetchRoutePath(path: string): void {
  if (!path || shouldSaveData()) return
  if (path === '/hot') {
    prefetchChunk('hot')
  } else if (path === '/following') {
    prefetchChunk('following')
  } else if (path === '/search' || path.startsWith('/search?')) {
    prefetchChunk('search')
  } else if (path === '/c') {
    prefetchChunk('communityLanding')
  } else if (/^\/c\/[^/]+\/p\//.test(path)) {
    prefetchChunk('communityLayout', 'post')
  } else if (/^\/c\/[^/]+\/new/.test(path)) {
    prefetchChunk('newPost')
  } else if (/^\/c\/[^/]+\/history/.test(path)) {
    prefetchChunk('communityHistory')
  } else if (/^\/c\/[^/]+\/manage/.test(path)) {
    prefetchChunk('communityManage')
  } else if (/^\/c\/[^/]+/.test(path)) {
    prefetchChunk('communityLayout', 'communityOverview')
  } else if (path === '/me' || path.startsWith('/me?')) {
    prefetchChunk('me')
  } else if (path.startsWith('/u/')) {
    prefetchChunk('userProfile')
  } else if (path.startsWith('/login')) {
    prefetchChunk('login')
  } else if (path.startsWith('/register')) {
    prefetchChunk('register')
  } else if (path === '/test') {
    prefetchChunk('test')
  }
}
