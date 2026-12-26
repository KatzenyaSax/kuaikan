import { Suspense, lazy } from 'react'
import type { ReactNode } from 'react'
import type { RouteObject } from 'react-router'
import { createBrowserRouter } from 'react-router'
import { routeLoaders } from '@/app/route-loaders'
import { AuthBootstrap, RequireAuth } from '@/features/auth/auth-gate'
import { ErrorDemoPage } from '@/routes/error-demo'
import { HomePage } from '@/routes/home'
import { RootLayout } from '@/routes/root'
import { RootErrorBoundary } from '@/routes/root-error'
import { Skeleton } from '@/shared/ui/skeleton'

const FollowingPage = lazy(() =>
  routeLoaders.following().then((m) => ({ default: m.FollowingPage })),
)
const CommunityLanding = lazy(() =>
  routeLoaders.communityLanding().then((m) => ({ default: m.CommunityLanding })),
)
const HotPage = lazy(() =>
  routeLoaders.hot().then((m) => ({ default: m.HotPage })),
)
const SearchPage = lazy(() =>
  routeLoaders.search().then((m) => ({ default: m.SearchPage })),
)
const CommunityLayout = lazy(() =>
  routeLoaders.communityLayout().then((m) => ({ default: m.CommunityLayout })),
)
const CommunityOverview = lazy(() =>
  routeLoaders.communityOverview().then((m) => ({ default: m.CommunityOverview })),
)
const CommunityHistoryPage = lazy(() =>
  routeLoaders.communityHistory().then((m) => ({ default: m.CommunityHistoryPage })),
)
const CommunityManagePage = lazy(() =>
  routeLoaders.communityManage().then((m) => ({ default: m.CommunityManagePage })),
)
const NewPostPage = lazy(() =>
  routeLoaders.newPost().then((m) => ({ default: m.NewPostPage })),
)
const PostPage = lazy(() =>
  routeLoaders.post().then((m) => ({ default: m.PostPage })),
)
const RegisterPage = lazy(() =>
  routeLoaders.register().then((m) => ({ default: m.RegisterPage })),
)
const TestPage = lazy(() =>
  routeLoaders.test().then((m) => ({ default: m.TestPage })),
)
const UserProfilePage = lazy(() =>
  routeLoaders.userProfile().then((m) => ({ default: m.UserProfilePage })),
)
const LoginPage = lazy(() =>
  routeLoaders.login().then((m) => ({ default: m.LoginPage })),
)
const MePage = lazy(() =>
  routeLoaders.me().then((m) => ({ default: m.MePage })),
)
const NotFoundPage = lazy(() =>
  routeLoaders.notFound().then((m) => ({ default: m.NotFoundPage })),
)

function PageFallback() {
  return (
    <div className="mx-auto max-w-5xl space-y-4 py-2">
      <Skeleton className="h-24 w-full" />
      <Skeleton className="h-64 w-full" />
    </div>
  )
}

function wrapLazy(node: ReactNode) {
  return <Suspense fallback={<PageFallback />}>{node}</Suspense>
}

/**
 * Dev-only 路由：import.meta.env.DEV 在生产构建期静态折叠为 false，
 * 整个分支被 Rollup/Rolldown 摇树移除（verify-p05 L1 守卫）。
 */
const devOnlyRoutes: RouteObject[] = import.meta.env.DEV
  ? [{ path: '__error-demo', element: <ErrorDemoPage /> }]
  : []

const routes: RouteObject[] = [
  {
    path: '/',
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
      { path: 'search', element: wrapLazy(<SearchPage />) },
      { path: 'c', element: wrapLazy(<CommunityLanding />) },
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
      { path: 'c/:name/history', element: wrapLazy(<CommunityHistoryPage />) },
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
      { path: 'u/:userId', element: wrapLazy(<UserProfilePage />) },
      { path: 'test', element: wrapLazy(<TestPage />) },
      ...devOnlyRoutes,
      { path: '*', element: wrapLazy(<NotFoundPage />) },
    ],
  },
]

export const router = createBrowserRouter(routes)
