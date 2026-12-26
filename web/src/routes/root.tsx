import { Suspense, lazy, useCallback, useEffect, useState } from 'react'
import { Link, NavLink, Outlet, ScrollRestoration, useLocation, useNavigate } from 'react-router'
import { Search } from 'lucide-react'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useAiStore } from '@/features/ai/ai-store'
import { useSession } from '@/features/auth/session'
import { useCommunityList, useMyCommunities } from '@/features/community/api'
import { useMessageStream, useUnread } from '@/features/notification/api'
import type { LiveSseEvent, MessageType } from '@/features/notification/api'
import { LiveMessageToast } from '@/features/notification/live-toast'
import { useHotRank } from '@/features/rank/api'

const CopilotDrawer = lazy(() =>
  import('@/features/ai/copilot-drawer').then((m) => ({ default: m.CopilotDrawer })),
)
const MessageDrawer = lazy(() =>
  import('@/features/notification/message-drawer').then((m) => ({ default: m.MessageDrawer })),
)
const CommandPalette = lazy(() =>
  import('@/features/search/command-palette').then((m) => ({ default: m.CommandPalette })),
)

function Masthead() {
  const { data } = useHotRank('day')
  const inRanking = useLocation().pathname === '/hot'
  const first = data?.items?.[0]
  const [date, setDate] = useState(() => new Date())
  useEffect(() => {
    const timer = window.setInterval(() => setDate(new Date()), 60000)
    return () => window.clearInterval(timer)
  }, [])
  return (
    <>
      <div className="masthead">
        <span className="motto">每条都有出处</span>
        <Link to="/" className="nameplate" aria-label="Kuaikan 快看社群首页">Kuaikan</Link>
        <Link to="/hot" className="weather">
          {inRanking ? <span>每五分钟更新</span> : first?.score != null ? (
            <><span>今日最高热度</span><strong>{first.score.toFixed(1)}</strong></>
          ) : '今日热榜'}
        </Link>
      </div>
      <div className="dateline">
        <span>快看社群</span>
        <time>{date.toLocaleDateString('zh-CN', { dateStyle: 'full' })}</time>
        <span>免费阅读</span>
      </div>
    </>
  )
}

const routes = [
  ['/', '头版'], ['/hot', '热榜'], ['/following', '关注'], ['/c', '社群'], ['/search', '搜索'],
] as const

export function RootLayout() {
  const location = useLocation()
  const navigate = useNavigate()
  const isAuth = useSession((s) => s.status === 'authenticated')
  const user = useSession((s) => s.user)
  const [drawerOpen, setDrawerOpen] = useState(false)
  const [drawerTab, setDrawerTab] = useState<MessageType>()
  const [paletteOpen, setPaletteOpen] = useState(false)
  const [liveToast, setLiveToast] = useState<LiveSseEvent | null>(null)
  const copilotOpen = useAiStore((s) => s.drawerOpen)
  const [copilotMounted, setCopilotMounted] = useState(() => useAiStore.getState().drawerOpen)
  const { data: myComms } = useMyCommunities(isAuth)
  const { data: allComms } = useCommunityList(null)
  const sections = myComms?.items?.length ? myComms.items : allComms?.items
  const openAiCopilot = useCallback(() => {
    if (!isAuth) {
      const back = location.pathname === '/login' ? '/' : location.pathname + location.search
      void navigate('/login?ask=1&returnTo=' + encodeURIComponent(back))
      return
    }
    useAiStore.getState().toggleDrawer()
  }, [isAuth, location, navigate])

  useEffect(() => useAiStore.subscribe((state) => {
    if (state.drawerOpen) {
      setDrawerOpen(false)
      setCopilotMounted(true)
    }
  }), [])

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const el = e.target as HTMLElement | null
      const shortcut = e.metaKey || e.ctrlKey
      const slash = e.key === '/' && !shortcut && !e.altKey &&
        !el?.matches('input, textarea, select') && !el?.isContentEditable
      if (slash || (shortcut && e.key.toLowerCase() === 'k')) {
        e.preventDefault()
        setPaletteOpen((v) => !v)
      } else if (shortcut && e.key.toLowerCase() === 'j') {
        e.preventDefault()
        setPaletteOpen(false)
        openAiCopilot()
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [openAiCopilot])

  const handleLiveEvent = useCallback((ev: LiveSseEvent) => setLiveToast(ev), [])
  const { connected: sseConnected } = useMessageStream(handleLiveEvent)
  const { data: unread } = useUnread()
  useEffect(() => {
    if (!liveToast) return
    const timer = window.setTimeout(() => setLiveToast(null), 5000)
    return () => window.clearTimeout(timer)
  }, [liveToast])

  const showMessages = (tab?: MessageType) => {
    useAiStore.getState().closeDrawer()
    setDrawerTab(tab)
    setDrawerOpen(true)
    setLiveToast(null)
  }
  const account = isAuth ? '/me' : '/login?returnTo=%2Fme'

  return (
    <div className="paper">
      <header>
        <Masthead />
        <div className="section-bar">
          <nav aria-label="版面导航" className="sections">
            {routes.map(([to, label]) => (
              <NavLink key={to} to={to} end={to === '/c'}
                className={to === '/hot' || to === '/c' ? 'desktop-section' : ''}
                data-testid={to === '/search' ? 'nav-search' : undefined}
                onPointerEnter={() => prefetchRoutePath(to)}>
                {label}
              </NavLink>
            ))}
            {isAuth && (
              <button data-testid="nav-messages" onClick={() => showMessages()}>
                消息{Boolean(unread?.total) && <b data-testid="nav-unread"> {unread?.total}</b>}
              </button>
            )}
            {sections?.map(({ name, id }) => name && (
              <NavLink key={id} className="section-topic" title={name} to={'/c/' + encodeURIComponent(name)}>
                <span>{name}</span>
              </NavLink>
            ))}
          </nav>
          <div className="tools">
            <button onClick={() => setPaletteOpen(true)} aria-label="快速搜索" title="快速搜索 (⌘K)">
              <Search size={16} strokeWidth={1.7} /><kbd>⌘ K</kbd>
            </button>
            <button data-testid="nav-ai" onClick={openAiCopilot}>问一问</button>
            {isAuth ? (
              <NavLink to="/me" data-testid="nav-user" className="ink-button">
                <span data-testid="nav-nickname">{user?.nickname || '我的'}</span>
              </NavLink>
            ) : (
              <><Link to="/register">注册</Link><Link to="/login" data-testid="nav-login" className="ink-button">登录</Link></>
            )}
          </div>
        </div>
      </header>
      <main><Outlet /></main>
      <footer className="colophon">
        <Link className="nameplate" to="/">Kuaikan</Link>
        <p>快看社群 · 每条都有出处</p>
      </footer>
      <nav data-testid="tabbar" aria-label="底部导航" className="tabbar">
        <NavLink to="/">头版</NavLink>
        <NavLink to="/hot">热榜</NavLink>
        <NavLink to="/c">社群</NavLink>
        <button onClick={openAiCopilot}>问一问</button>
        <NavLink to={account}>我的</NavLink>
      </nav>
      <ScrollRestoration />
      {drawerOpen && (
        <Suspense fallback={null}>
          <MessageDrawer open onClose={() => setDrawerOpen(false)}
            initialTab={drawerTab} sseConnected={sseConnected} />
        </Suspense>
      )}
      {liveToast && <LiveMessageToast event={liveToast}
        onDismiss={() => setLiveToast(null)} onOpenDrawer={showMessages} />}
      {isAuth && copilotMounted && (
        <Suspense fallback={null}>
          <CopilotDrawer key={user?.userId} open={copilotOpen} onClose={() => useAiStore.getState().closeDrawer()} />
        </Suspense>
      )}
      {paletteOpen && (
        <Suspense fallback={null}>
          <CommandPalette open onClose={() => setPaletteOpen(false)} onOpenAi={openAiCopilot} />
        </Suspense>
      )}
    </div>
  )
}
