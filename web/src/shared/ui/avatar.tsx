import { useState } from 'react'
import { cn } from '@/shared/lib/cn'

const sizes = { xs: 18, sm: 36, md: 40, lg: 56, xl: 80 }

export type AvatarProps = {
  name: string
  src?: string | null | undefined
  size?: keyof typeof sizes
  className?: string
  testId?: string
}

export function Avatar({ name, src, size = 'md', className, testId }: AvatarProps) {
  const [failed, setFailed] = useState<string | null>(null)
  const url = src?.trim()
  const width = sizes[size]
  const initial = (Array.from(name.trim())[0] || '?').toUpperCase()
  return (
    <span data-testid={testId ?? 'avatar'} className={cn('portrait', className)}
      style={{ width, height: width, fontSize: Math.max(11, width * 0.5) }} aria-hidden="true">
      {url && url !== failed ? (
        <img src={url} alt="" loading="lazy" decoding="async" data-testid="avatar-image"
          onError={() => setFailed(url)} className="h-full w-full object-cover" />
      ) : initial}
    </span>
  )
}
