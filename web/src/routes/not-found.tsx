import { Link } from 'react-router'
import { Compass } from 'lucide-react'
import { Empty } from '@/shared/ui/empty'

export function NotFoundPage() {
  return (
    <div className="mx-auto max-w-xl py-16">
      <Empty
        title="404 · 页面未找到"
        description="页面可能已移走，请检查地址或返回头版。"
        icon={<Compass className="h-5 w-5" />}
        action={
          <Link
            to="/"
            className="btn-signal inline-flex h-10 items-center rounded-[2px] px-5 text-sm"
          >
            返回头版
          </Link>
        }
      />
    </div>
  )
}
