import { useNavigate } from 'react-router'
import { Heart, Star } from 'lucide-react'
import { useSession } from '@/features/auth/session'
import { useToggleFavorite, useToggleLike } from '@/features/interaction/api'
import { cn } from '@/shared/lib/cn'

export function LikeButton({
  targetType,
  targetId,
  liked,
  count,
  compact = false,
}: {
  targetType: 'POST' | 'COMMENT'
  targetId: string
  liked: boolean
  count: number
  compact?: boolean
}) {
  const navigate = useNavigate()
  const status = useSession((s) => s.status)
  const toggle = useToggleLike()

  const handleClick = () => {
    if (status !== 'authenticated') {
      void navigate('/login')
      return
    }
    toggle.mutate({
      liked,
      body: { targetType, targetId },
    })
  }

  return (
    <button
      type="button"
      disabled={toggle.isPending}
      data-testid={liked ? 'btn-liked' : 'btn-like'}
      aria-pressed={liked}
      onClick={handleClick}
      className={cn(
        'relative inline-flex cursor-pointer items-center gap-1.5 rounded-xl border font-semibold transition-all duration-200 select-none active:scale-95 disabled:opacity-60',
        compact ? 'h-7 px-2.5 text-xs' : 'h-10 px-4 text-sm',
        liked
          ? 'border-[#FB7185]/50 bg-[#FB7185]/16 text-[#FB7185] shadow-[0_0_20px_-6px_rgba(251,113,133,0.65)]'
          : 'border-[var(--border-glass-strong)] bg-[var(--bg-surface)] text-secondary-foreground hover:border-[#FB7185]/45 hover:text-[#FB7185]',
      )}
    >
      <span className={cn('inline-flex transition-transform duration-200', liked && 'scale-110')}>
        <Heart className={cn(compact ? 'h-3.5 w-3.5' : 'h-4 w-4', liked && 'fill-current')} />
      </span>
      <span className="tabular-nums">{String(count)}</span>
    </button>
  )
}

export function FavoriteButton({
  targetId,
  favorited,
  count,
}: {
  targetId: string
  favorited: boolean
  count: number
}) {
  const navigate = useNavigate()
  const status = useSession((s) => s.status)
  const toggle = useToggleFavorite()

  const handleClick = () => {
    if (status !== 'authenticated') {
      void navigate('/login')
      return
    }
    toggle.mutate({
      favorited,
      body: { targetType: 'POST', targetId },
    })
  }

  return (
    <button
      type="button"
      disabled={toggle.isPending}
      data-testid={favorited ? 'btn-favorited' : 'btn-favorite'}
      aria-pressed={favorited}
      onClick={handleClick}
      className={cn(
        'relative inline-flex h-10 cursor-pointer items-center gap-1.5 rounded-xl border px-4 text-sm font-semibold transition-all duration-200 select-none active:scale-95 disabled:opacity-60',
        favorited
          ? 'border-[#FBBF24]/50 bg-[#FBBF24]/16 text-[#FBBF24] shadow-[0_0_20px_-6px_rgba(251,191,36,0.65)]'
          : 'border-[var(--border-glass-strong)] bg-[var(--bg-surface)] text-secondary-foreground hover:border-[#FBBF24]/45 hover:text-[#FBBF24]',
      )}
    >
      <span className={cn('inline-flex transition-transform duration-200', favorited && 'scale-110')}>
        <Star className={cn('h-4 w-4', favorited && 'fill-current')} />
      </span>
      <span className="tabular-nums">{String(count)}</span>
    </button>
  )
}
