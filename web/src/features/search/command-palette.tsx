import { useCallback, useEffect, useMemo, useState } from 'react'
import { createPortal } from 'react-dom'
import { useNavigate } from 'react-router'
import {
  ArrowRight,
  Compass,
  CornerDownLeft,
  Flame,
  Search,
  Sparkles,
  Terminal,
  User,
  Users,
  X,
} from 'lucide-react'
import { prefetchRoutePath } from '@/app/route-loaders'
import { useCommunityList } from '@/features/community/api'
import { useSearchPosts } from '@/features/search/api'
import { HighlightedText } from '@/features/search/highlight'
import { cn } from '@/shared/lib/cn'
import { relativeTime } from '@/shared/lib/time'

type CommandAction = {
  id: string
  group: 'hit' | 'community' | 'nav' | 'system'
  label: string
  meta?: string | undefined
  run: () => void
}

export function CommandPalette({
  open,
  onClose,
  onOpenAi,
}: {
  open: boolean
  onClose: () => void
  onOpenAi?: () => void
}) {
  const navigate = useNavigate()

  const [rawQuery, setRawQuery] = useState('')
  const [debounced, setDebounced] = useState('')
  const [activeIndex, setActiveIndex] = useState(0)

  useEffect(() => {
    const t = window.setTimeout(() => setDebounced(rawQuery.trim()), 180)
    return () => window.clearTimeout(t)
  }, [rawQuery])

  const searchQuery = useSearchPosts({
    q: open ? debounced : '',
    sort: 'relevance',
    communityId: '',
  })
  const { data: commData } = useCommunityList(null)

  const hits = useMemo(
    () => (searchQuery.data?.pages[0]?.items ?? []).slice(0, 6),
    [searchQuery.data],
  )
  const communities = useMemo(
    () =>
      (commData?.items ?? [])
        .filter((c) => {
          if (!debounced) return true
          const q = debounced.toLowerCase()
          return (
            (c.name ?? '').toLowerCase().includes(q) ||
            (c.description ?? '').toLowerCase().includes(q)
          )
        })
        .slice(0, 6),
    [commData, debounced],
  )

  const goTo = useCallback(
    (path: string) => {
      onClose()
      setRawQuery('')
      void navigate(path)
    },
    [navigate, onClose],
  )

  const submitFullSearch = useCallback(() => {
    const q = rawQuery.trim()
    if (!q) return
    goTo(`/search?q=${encodeURIComponent(q)}`)
  }, [goTo, rawQuery])

  const flatActions = useMemo<CommandAction[]>(() => {
    const list: CommandAction[] = []
    if (debounced) {
      for (const item of hits) {
        const cName = item.communityName ?? ''
        const href =
          cName && item.postId
            ? `/c/${encodeURIComponent(cName)}/p/${encodeURIComponent(item.postId)}`
            : `/search?q=${encodeURIComponent(debounced)}`
        list.push({
          id: `hit-${item.postId ?? ''}`,
          group: 'hit',
          label: item.title ?? '',
          run: () => goTo(href),
        })
      }
    }
    for (const c of communities) {
      const name = c.name ?? ''
      list.push({
        id: `comm-${c.id ?? name}`,
        group: 'community',
        label: name,
        run: () => goTo(`/c/${encodeURIComponent(name)}`),
      })
    }
    if (!debounced) {
      list.push(
        { id: 'nav-home', group: 'nav', label: '头版', run: () => goTo('/') },
        { id: 'nav-hot', group: 'nav', label: '社群热榜', run: () => goTo('/hot') },
        { id: 'nav-following', group: 'nav', label: '关注动态', run: () => goTo('/following') },
        { id: 'nav-me', group: 'nav', label: '个人中心', run: () => goTo('/me') },
      )
      if (onOpenAi) {
        list.push({
          id: 'sys-ai',
          group: 'system',
          label: '问一问',
          run: () => {
            onClose()
            onOpenAi()
          },
        })
      }
    }
    return list
  }, [communities, debounced, goTo, hits, onClose, onOpenAi])

  const clampedIndex = flatActions.length > 0 ? Math.min(activeIndex, flatActions.length - 1) : 0

  useEffect(() => {
    if (!open) return
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.preventDefault()
        onClose()
      } else if (e.key === 'ArrowDown') {
        e.preventDefault()
        setActiveIndex((i) => (flatActions.length > 0 ? (i + 1) % flatActions.length : 0))
      } else if (e.key === 'ArrowUp') {
        e.preventDefault()
        setActiveIndex((i) =>
          flatActions.length > 0 ? (i - 1 + flatActions.length) % flatActions.length : 0,
        )
      } else if (e.key === 'Enter' && !e.isComposing) {
        if (flatActions.length > 0 && flatActions[clampedIndex]) {
          e.preventDefault()
          flatActions[clampedIndex].run()
        } else if (rawQuery.trim()) {
          e.preventDefault()
          submitFullSearch()
        }
      }
    }
    window.addEventListener('keydown', onKey)
    return () => window.removeEventListener('keydown', onKey)
  }, [open, onClose, flatActions, clampedIndex, rawQuery, submitFullSearch])

  if (!open) return null

  let cursorIdx = 0
  const nextIndex = () => cursorIdx++

  const content = (
    <div
      className="fixed inset-0 z-50 flex items-start justify-center px-4 pt-[10vh]"
      style={{ contain: 'layout style' }}
    >
      <div onClick={onClose} className="animate-kk-fade-in fixed inset-0 bg-black/70" />

      <div
        role="dialog"
        aria-modal="true"
        aria-label="全局命令搜索面板"
        className="mono-panel-strong animate-kk-scale-in relative z-10 w-full max-w-2xl overflow-hidden rounded-[2px]"
      >
        <div className="h-[2px] w-full bg-[var(--accent)]" />

        {/* 命令输入行 */}
        <form
          onSubmit={(e) => {
            e.preventDefault()
            submitFullSearch()
          }}
          className="flex items-center gap-3 border-b border-[var(--line)] bg-[var(--bg-surface)] px-4 py-3.5"
        >
          <Terminal className="h-4 w-4 shrink-0 text-primary" />
          <input
            autoFocus
            type="text"
            value={rawQuery}
            onChange={(e) => {
              setRawQuery(e.target.value)
              setActiveIndex(0)
            }}
            placeholder="查找帖子或社群…"
            className="flex-1 bg-transparent text-sm text-foreground placeholder:text-muted-foreground focus:outline-none sm:text-base"
          />
          {rawQuery && (
            <button
              type="button"
              onClick={() => {
                setRawQuery('')
                setActiveIndex(0)
              }}
              className="cursor-pointer p-1 text-muted-foreground hover:text-foreground"
            >
              <X className="h-4 w-4" />
            </button>
          )}
          <kbd className="hidden border border-[var(--line-strong)] bg-[var(--bg-input)] px-1.5 py-0.5 font-mono text-[10px] text-muted-foreground sm:inline-block">
            ESC
          </kbd>
        </form>

        {/* 内容区 */}
        <div className="max-h-[58vh] space-y-5 overflow-y-auto overscroll-contain p-4">
          {debounced && (
            <div className="space-y-1.5">
              <div className="flex items-center justify-between px-1">
                <span className="font-mono text-[10px] font-semibold tracking-widest text-muted-foreground uppercase">
                  全站帖子
                </span>
                <button
                  type="button"
                  onClick={submitFullSearch}
                  className="inline-flex cursor-pointer items-center gap-1 font-mono text-[11px] font-semibold text-primary hover:underline"
                >
                  全部结果 <ArrowRight className="h-3 w-3" />
                </button>
              </div>

              {searchQuery.isPending ? (
                <p className="py-5 text-center font-mono text-xs text-muted-foreground">
                  搜索中…
                </p>
              ) : hits.length === 0 ? (
                <p className="border border-dashed border-[var(--line)] bg-[var(--bg-input)] px-4 py-5 text-center text-xs text-muted-foreground">
                  未匹配到包含「{debounced}」的帖子
                </p>
              ) : (
                <div className="space-y-1">
                  {hits.map((item) => {
                    const idx = nextIndex()
                    const active = idx === clampedIndex
                    const cName = item.communityName ?? ''
                    const href =
                      cName && item.postId
                        ? `/c/${encodeURIComponent(cName)}/p/${encodeURIComponent(item.postId)}`
                        : `/search?q=${encodeURIComponent(debounced)}`
                    return (
                      <button
                        key={item.postId}
                        type="button"
                        onMouseEnter={() => {
                          setActiveIndex(idx)
                          prefetchRoutePath(href)
                        }}
                        onClick={() => goTo(href)}
                        className={cn(
                          'flex w-full cursor-pointer flex-col gap-1 border-l-2 px-3 py-2.5 text-left transition-colors',
                          active
                            ? 'border-[var(--accent)] bg-[var(--bg-surface-hover)]'
                            : 'border-transparent hover:bg-[var(--bg-surface-hover)]',
                        )}
                      >
                        <div className="flex items-center justify-between gap-2">
                          <span className="truncate text-sm font-semibold text-foreground">
                            <HighlightedText text={item.titleHighlight || item.title} />
                          </span>
                          <span className="tabular-nums shrink-0 font-mono text-[10px] text-muted-foreground">
                            {relativeTime(item.createdAt)}
                          </span>
                        </div>
                        {item.bodySnippet && (
                          <p className="line-clamp-1 text-xs text-muted-foreground">
                            <HighlightedText text={item.bodySnippet} stripMarkdown />
                          </p>
                        )}
                        <div className="flex items-center gap-2 font-mono text-[10px] text-muted-foreground">
                          {cName && <span className="text-primary">#{cName}</span>}
                          {item.authorNickname && <span>/ {item.authorNickname}</span>}
                        </div>
                      </button>
                    )
                  })}
                </div>
              )}
            </div>
          )}

          {communities.length > 0 && (
            <div className="space-y-1.5">
              <p className="px-1 font-mono text-[10px] font-semibold tracking-widest text-muted-foreground uppercase">
                {debounced ? '匹配的社群' : '社群直达'}
              </p>
              <div className="hairline-grid grid-cols-1 sm:grid-cols-2">
                {communities.map((c) => {
                  const idx = nextIndex()
                  const active = idx === clampedIndex
                  const name = c.name ?? ''
                  const to = `/c/${encodeURIComponent(name)}`
                  return (
                    <button
                      key={c.id}
                      type="button"
                      onMouseEnter={() => {
                        setActiveIndex(idx)
                        prefetchRoutePath(to)
                      }}
                      onClick={() => goTo(to)}
                      className={cn(
                        'flex cursor-pointer items-center gap-2.5 px-3 py-2.5 text-left transition-colors',
                        active
                          ? 'bg-[var(--color-primary-soft)]'
                          : 'bg-[var(--bg-surface)] hover:bg-[var(--bg-surface-hover)]',
                      )}
                    >
                      <span className="min-w-0 flex-1 truncate text-xs font-bold text-foreground">
                        {name}
                      </span>
                      <span className="tabular-nums font-mono text-[10px] text-muted-foreground">
                        {String(c.memberCount ?? 0)}
                      </span>
                    </button>
                  )
                })}
              </div>
            </div>
          )}

          {!debounced && (
            <>
              <div className="space-y-1.5">
                <p className="px-1 font-mono text-[10px] font-semibold tracking-widest text-muted-foreground uppercase">
                  快速访问
                </p>
                <div className="grid grid-cols-2 gap-1.5 sm:grid-cols-4">
                  {[
                    { to: '/', label: '头版', icon: Compass },
                    { to: '/hot', label: '社群热榜', icon: Flame },
                    { to: '/following', label: '关注动态', icon: Users },
                    { to: '/me', label: '个人中心', icon: User },
                  ].map((nav) => {
                    const idx = nextIndex()
                    const active = idx === clampedIndex
                    return (
                      <button
                        key={nav.to}
                        type="button"
                        onMouseEnter={() => {
                          setActiveIndex(idx)
                          prefetchRoutePath(nav.to)
                        }}
                        onClick={() => goTo(nav.to)}
                        className={cn(
                          'flex cursor-pointer items-center gap-2 border px-3 py-2 text-xs font-semibold transition-colors',
                          active
                            ? 'border-[var(--accent)] bg-[var(--accent)] text-[var(--accent-fg)]'
                            : 'border-[var(--line)] bg-[var(--bg-surface)] text-secondary-foreground hover:border-[var(--line-strong)] hover:text-foreground',
                        )}
                      >
                        <nav.icon className="h-3.5 w-3.5" />
                        <span>{nav.label}</span>
                      </button>
                    )
                  })}
                </div>
              </div>

              <div className="space-y-1.5">
                <p className="px-1 font-mono text-[10px] font-semibold tracking-widest text-muted-foreground uppercase">
                  助手
                </p>
                <div className="space-y-1">
                  {onOpenAi &&
                    (() => {
                      const idx = nextIndex()
                      const active = idx === clampedIndex
                      return (
                        <button
                          type="button"
                          onMouseEnter={() => setActiveIndex(idx)}
                          onClick={() => {
                            onClose()
                            onOpenAi()
                          }}
                          className={cn(
                            'flex w-full cursor-pointer items-center justify-between border-l-2 px-3 py-2 text-xs font-medium transition-colors',
                            active
                              ? 'border-[var(--accent)] bg-[var(--bg-surface-hover)] text-foreground'
                              : 'border-transparent text-secondary-foreground hover:bg-[var(--bg-surface-hover)]',
                          )}
                        >
                          <span className="inline-flex items-center gap-2">
                            <Sparkles className="h-3.5 w-3.5 text-primary" />
                            问一问
                          </span>
                          <span className="font-mono text-[10px] text-muted-foreground">⌘J</span>
                        </button>
                      )
                    })()}
                </div>
              </div>
            </>
          )}
        </div>

        {/* 底部快捷键指示条 */}
        <div className="flex items-center justify-between border-t border-[var(--line)] bg-[var(--bg-input)] px-4 py-2 font-mono text-[10px] text-muted-foreground">
          <div className="flex items-center gap-3">
            <span className="inline-flex items-center gap-1">
              <Search className="h-3 w-3 text-primary" />
              ↑↓ 选择
            </span>
            <span className="inline-flex items-center gap-1">
              <CornerDownLeft className="h-3 w-3 text-primary" />
              回车打开
            </span>
          </div>
          <span>快捷搜索</span>
        </div>
      </div>
    </div>
  )

  return typeof document !== 'undefined' ? createPortal(content, document.body) : content
}
