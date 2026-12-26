import { useCallback, useEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import { useNavigate } from 'react-router'
import { Heart, Star } from 'lucide-react'
import { useSession } from '@/features/auth/session'
import {
  type InteractionTargetType,
  useToggleFavorite,
  useToggleLike,
} from '@/features/interaction/api'
import { ApiError } from '@/shared/api/api-error'
import { cn } from '@/shared/lib/cn'
import { Toast } from '@/shared/ui/toast'

function useInteractionErrorToast() {
  const [errorMsg, setErrorMsg] = useState<string | null>(null)
  const timerRef = useRef<number | null>(null)

  const clear = useCallback(() => {
    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current)
      timerRef.current = null
    }
    setErrorMsg(null)
  }, [])

  const showError = useCallback((err: unknown) => {
    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current)
    }
    setErrorMsg(err instanceof ApiError ? err.message : '操作失败，请稍后重试')
    timerRef.current = window.setTimeout(() => {
      timerRef.current = null
      setErrorMsg(null)
    }, 3500)
  }, [])

  useEffect(() => {
    return () => {
      if (timerRef.current !== null) {
        window.clearTimeout(timerRef.current)
      }
    }
  }, [])

  const toastPortal =
    errorMsg && typeof document !== 'undefined'
      ? createPortal(
          <div className="fixed right-5 bottom-5 z-50 max-w-sm">
            <Toast tone="danger" message={errorMsg} onClose={clear} />
          </div>,
          document.body,
        )
      : null

  return { clear, showError, toastPortal }
}

export function LikeButton({
  targetType,
  targetId,
  liked,
  count,
  compact = false,
}: {
  targetType: InteractionTargetType
  targetId: string
  liked: boolean
  count: number
  compact?: boolean
}) {
  const navigate = useNavigate()
  const status = useSession((s) => s.status)
  const toggle = useToggleLike()
  const { clear, showError, toastPortal } = useInteractionErrorToast()

  const handleClick = () => {
    if (status !== 'authenticated') {
      void navigate('/login')
      return
    }
    clear()
    toggle.mutate(
      {
        liked,
        body: { targetType, targetId },
      },
      { onError: showError },
    )
  }

  return (
    <>
      <button
        type="button"
        disabled={toggle.isPending}
        data-testid={liked ? 'btn-liked' : 'btn-like'}
        aria-label={liked ? '取消点赞' : '点赞'}
        aria-pressed={liked}
        onClick={handleClick}
        className={cn(
          'inline-flex cursor-pointer items-center gap-1.5 rounded-[2px] border font-mono font-bold transition-colors select-none active:translate-y-px disabled:opacity-60',
          compact ? 'h-7 px-2 text-[11px]' : 'h-9 px-3.5 text-xs',
          liked
            ? 'border-danger bg-danger text-white'
            : 'border-[var(--line-strong)] bg-[var(--bg-surface)] text-secondary-foreground hover:border-danger hover:text-danger',
        )}
      >
        <Heart className={cn(compact ? 'h-3 w-3' : 'h-3.5 w-3.5', liked && 'fill-current')} />
        <span className="tabular-nums">{String(count)}</span>
      </button>
      {toastPortal}
    </>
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
  const { clear, showError, toastPortal } = useInteractionErrorToast()

  const handleClick = () => {
    if (status !== 'authenticated') {
      void navigate('/login')
      return
    }
    clear()
    toggle.mutate(
      {
        favorited,
        body: { targetType: 'post', targetId },
      },
      { onError: showError },
    )
  }

  return (
    <>
      <button
        type="button"
        disabled={toggle.isPending}
        data-testid={favorited ? 'btn-favorited' : 'btn-favorite'}
        aria-label={favorited ? '取消收藏' : '收藏'}
        aria-pressed={favorited}
        onClick={handleClick}
        className={cn(
          'inline-flex h-9 cursor-pointer items-center gap-1.5 rounded-[2px] border px-3.5 font-mono text-xs font-bold transition-colors select-none active:translate-y-px disabled:opacity-60',
          favorited
            ? 'border-warning bg-warning text-white'
            : 'border-[var(--line-strong)] bg-[var(--bg-surface)] text-secondary-foreground hover:border-warning hover:text-warning',
        )}
      >
        <Star className={cn('h-3.5 w-3.5', favorited && 'fill-current')} />
        {favorited ? '已收藏' : '收藏'}
        <span className="tabular-nums">{String(count)}</span>
      </button>
      {toastPortal}
    </>
  )
}
