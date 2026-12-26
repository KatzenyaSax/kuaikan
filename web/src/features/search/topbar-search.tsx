import { useState } from 'react'
import { useNavigate } from 'react-router'
import { Search } from 'lucide-react'
import { prefetchRoutePath } from '@/app/route-loaders'

export function TopbarSearch({ onOpenPalette }: { onOpenPalette?: () => void }) {
  const navigate = useNavigate()
  const [value, setValue] = useState('')

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    const q = value.trim()
    if (!q) {
      onOpenPalette?.()
      return
    }
    void navigate(`/search?q=${encodeURIComponent(q)}`)
  }

  return (
    <form
      onSubmit={handleSubmit}
      className="group relative flex h-8 w-full max-w-md items-center rounded-[2px] border border-[var(--line-strong)] bg-[var(--bg-input)] px-3 transition-colors focus-within:border-[var(--accent)]"
    >
      <Search className="mr-2 h-3.5 w-3.5 shrink-0 text-muted-foreground transition-colors group-focus-within:text-primary" />
      <input
        type="search"
        value={value}
        onFocus={() => prefetchRoutePath('/search')}
        onChange={(e) => setValue(e.target.value)}
        placeholder="检索帖子、话题、社群… ( / )"
        data-testid="topbar-search-input"
        aria-label="全站搜索"
        className="w-full bg-transparent text-xs text-foreground placeholder:text-muted-foreground/75 focus:outline-none sm:text-sm"
      />
      {onOpenPalette && (
        <button
          type="button"
          onClick={onOpenPalette}
          title="打开 ⌘K 命令面板"
          className="ml-2 hidden shrink-0 cursor-pointer items-center border border-[var(--line)] bg-[var(--bg-surface)] px-1.5 py-0.5 font-mono text-[10px] font-semibold text-muted-foreground transition-colors hover:border-[var(--accent)] hover:text-foreground sm:inline-flex"
        >
          ⌘K
        </button>
      )}
    </form>
  )
}
