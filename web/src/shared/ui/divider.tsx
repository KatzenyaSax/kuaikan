import { cn } from '@/shared/lib/cn'

export function Divider({ className }: { className?: string }) {
  return <hr className={cn('my-4 h-px border-0 bg-[var(--line)]', className)} />
}
