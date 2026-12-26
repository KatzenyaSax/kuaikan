import { useState } from 'react'
import { Link } from 'react-router'
import { ChevronDown, Layers, Users } from 'lucide-react'
import { useCommunityList } from '@/features/community/api'
import { Avatar } from '@/shared/ui/avatar'
import { Sheet } from '@/shared/ui/sheet'
import { cn } from '@/shared/lib/cn'

export function CommunitySwitcher({ currentName }: { currentName: string }) {
  const [open, setOpen] = useState(false)
  const { data } = useCommunityList(null)
  const items = data?.items ?? []

  return (
    <>
      <button
        type="button"
        data-testid="btn-community-switcher"
        onClick={() => setOpen(true)}
        className="inline-flex h-8 cursor-pointer items-center gap-1.5 rounded-[2px] border border-[var(--line-strong)] bg-[var(--bg-input)] px-2.5 text-xs font-semibold text-secondary-foreground transition-colors hover:border-[var(--accent)] hover:text-foreground"
      >
        <Layers className="h-3.5 w-3.5 text-primary" />
        <span>切换</span>
        <ChevronDown className="h-3 w-3 opacity-70" />
      </button>

      <Sheet
        open={open}
        onClose={() => setOpen(false)}
        side="left"
        title="切换社群"
        subtitle={`共 ${String(items.length)} 个社群`}
      >
        <div className="divide-y divide-[var(--line)] border border-[var(--line)]">
          {items.map((c) => {
            const name = c.name ?? ''
            const active = name === currentName
            return (
              <Link
                key={c.id}
                to={`/c/${encodeURIComponent(name)}`}
                data-testid="community-sheet-item"
                onClick={() => setOpen(false)}
                className={cn(
                  'flex items-center gap-3 border-l-[3px] px-3 py-2.5 transition-colors',
                  active
                    ? 'border-[var(--accent)] bg-[var(--bg-surface-hover)]'
                    : 'border-transparent bg-[var(--bg-surface)] hover:bg-[var(--bg-surface-hover)]',
                )}
              >
                <Avatar name={name} src={c.avatarUrl} size="sm" />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-bold text-foreground">{name}</p>
                </div>
                <span className="tabular-nums inline-flex items-center gap-1 font-mono text-[11px] text-muted-foreground">
                  <Users className="h-3 w-3" />
                  {String(c.memberCount ?? 0)}
                </span>
              </Link>
            )
          })}
        </div>
      </Sheet>
    </>
  )
}
