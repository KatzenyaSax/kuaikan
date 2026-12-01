import { Suspense, lazy } from 'react'
import type { ReactNode } from 'react'
import type { RouteObject } from 'react-router'
import { createBrowserRouter } from 'react-router'
import { RootLayout } from '@/routes/root'
import { HomePage } from '@/routes/home'
import { AuthBootstrap, RequireAuth } from '@/features/auth/auth-gate'
import { RootErrorBoundary } from '@/routes/root-error'
import { ErrorDemoPage } from '@/routes/error-demo'
import { Skeleton } from '@/shared/ui/skeleton'

const FollowingPage = lazy(() =>
  import('@/routes/following').then((m) => ({ default: m.FollowingPage })),
)
const CommunityLanding = lazy(() =>
  import('@/routes/community-landing').then((m) => ({ default: m.CommunityLanding })),
)
const HotPage = lazy(() =>
  import('@/routes/hot').then((m) => ({ default: m.HotPage })),
)
const SearchPage = lazy(() =>
  import('@/routes/search').then((m) => ({ default: m.SearchPage })),
)
const CommunityLayout = lazy(() =>
  import('@/features/community/community-layout').then((m) => ({ default: m.CommunityLayout })),
)
const CommunityOverview = lazy(() =>
  import('@/features/community/community-overview').then((m) => ({ default: m.CommunityOverview })),
)
const CommunityHistoryPage = lazy(() =>
  import('@/routes/community-history').then((m) => ({ default: m.CommunityHistoryPage })),
)
const CommunityManagePage = lazy(() =>
  import('@/routes/community-manage').then((m) => ({ default: m.CommunityManagePage })),
)
const NewPostPage = lazy(() =>
  import('@/routes/new-post').then((m) => ({ default: m.NewPostPage })),
)
const PostPage = lazy(() =>
  import('@/routes/post').then((m) => ({ default: m.PostPage })),
)
const RegisterPage = lazy(() =>
  import('@/routes/register').then((m) => ({ default: m.RegisterPage })),
)
const TestPage = lazy(() =>
  import('@/routes/test').then((m) => ({ default: m.TestPage })),
)
const UserProfilePage = lazy(() =>
  import('@/routes/user-profile').then((m) => ({ default: m.UserProfilePage })),
)
const LoginPage = lazy(() =>
  import('@/routes/login').then((m) => ({ default: m.LoginPage })),
)
const MePage = lazy(() =>
  import('@/routes/me').then((m) => ({ default: m.MePage })),
)
const NotFoundPage = lazy(() =>
  import('@/routes/not-found').then((m) => ({ default: m.NotFoundPage })),
)

function PageFallback() {
  return (
    <div className="mx-auto max-w-4xl space-y-4">
      <Skeleton className="h-32 w-full rounded-3xl" />
      <Skeleton className="h-56 w-full rounded-3xl" />
    </div>
  )
}

function wrapLazy(node: ReactNode) {
  return <Suspense fallback={<PageFallback />}>{node}</Suspense>
}

/**
 * Dev-only 路由：用来随时验证 ErrorBoundary 真的能兜住渲染期异常。
 *
 * import.meta.env.DEV 在构建时被替换为 false，整个分支会被 Rollup 摇掉，
 * 因此 __error-demo 不应出现在生产产物里（由 P0.5 的 L1 断言检查）。
 * 这样就不需要"临时加个路由试完再删"这种不可复现的验证方式。
 */
const devOnlyRoutes: RouteObject[] = import.meta.env.DEV
  ? [{ path: '__error-demo', element: <ErrorDemoPage /> }]
  : []

const routes: RouteObject[] = [
  {
    path: '/',
    // AuthBootstrap 启动即并发发起静默续期，不阻塞公开首屏渲染
    element: (
      <AuthBootstrap>
        <RootLayout />
      </AuthBootstrap>
    ),
    errorElement: <RootErrorBoundary />,
    children: [
      { index: true, element: <HomePage /> },
      { path: 'following', element: wrapLazy(<FollowingPage />) },
      { path: 'hot', element: wrapLazy(<HotPage />) },
      // 全站搜索：**公开路由**（游客可读）。状态全部住在查询参数里（q / sort / communityId），
      // 刷新与分享都能还原；不套 RequireAuth —— 搜索是"把公开内容带出去"。
      { path: 'search', element: wrapLazy(<SearchPage />) },
      // 社群入口：没带具体社群时由这个页面自己决定去哪
      { path: 'c', element: wrapLazy(<CommunityLanding />) },
      // 社群名本身就是标识（没有 slug），服务端按规范化后的名称查找
      // 双栏布局：左列表 + 右正文。index 是社群概览（右栏空态）。
      {
        path: 'c/:name',
        element: wrapLazy(<CommunityLayout />),
        children: [
          { index: true, element: wrapLazy(<CommunityOverview />) },
          { path: 'p/:postId', element: wrapLazy(<PostPage />) },
        ],
      },
      {
        path: 'c/:name/new',
        element: (
          <RequireAuth>
            {wrapLazy(<NewPostPage />)}
          </RequireAuth>
        ),
      },
      // 社群历史：**公开**单栏页，不套双栏（历史是这个社群的档案，不是“读帖子”）。
      // 与 /c/:name 并列而不是它的子路由：子路由会继承双栏布局，
      // 而历史页需要整页 980px。
      { path: 'c/:name/history', element: wrapLazy(<CommunityHistoryPage />) },
      // 管理台：需登录。非管理员由页面自己渲染「无权限」+ 返回链接——
      // 比直接 404 或跳走更诚实（他确实有权知道这个社群有管理台）。
      {
        path: 'c/:name/manage',
        element: (
          <RequireAuth>
            {wrapLazy(<CommunityManagePage />)}
          </RequireAuth>
        ),
      },
      { path: 'register', element: wrapLazy(<RegisterPage />) },
      { path: 'login', element: wrapLazy(<LoginPage />) },
      {
        path: 'me',
        element: (
          <RequireAuth>
            {wrapLazy(<MePage />)}
          </RequireAuth>
        ),
      },
      // 用户主页（占位）。评论区里的 @某人 需要点得动
      { path: 'u/:userId', element: wrapLazy(<UserProfilePage />) },
      { path: 'test', element: wrapLazy(<TestPage />) },
      ...devOnlyRoutes,
      { path: '*', element: wrapLazy(<NotFoundPage />) },
    ],
  },
]

export const router = createBrowserRouter(routes)
