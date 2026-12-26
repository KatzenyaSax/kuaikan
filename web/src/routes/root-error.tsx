import { isRouteErrorResponse, Link, useRouteError } from 'react-router'
import { AlertTriangle, RotateCcw } from 'lucide-react'
import { Button } from '@/shared/ui/button'
import { Card } from '@/shared/ui/card'

export function RootErrorBoundary() {
  const err = useRouteError()
  const message = isRouteErrorResponse(err)
    ? `${String(err.status)} ${err.statusText}`
    : err instanceof Error
      ? err.message
      : '页面渲染时发生未知异常'

  return (
    <div className="relative flex min-h-dvh items-center justify-center p-6 text-foreground">
      <Card padding="none" strong className="w-full max-w-md overflow-hidden text-center">
        <div className="h-[3px] w-full bg-danger" />
        <div className="p-7">
          <div className="mx-auto mb-4 flex h-12 w-12 items-center justify-center border border-danger/50 bg-[var(--color-danger-soft)] text-danger">
            <AlertTriangle className="h-6 w-6" />
          </div>
          <p className="font-mono text-[10px] font-bold tracking-widest text-danger uppercase">
            快看社群
          </p>
          <h1 className="mt-1 font-display text-xl font-bold text-foreground">
            页面渲染中断
          </h1>
          <p className="mt-3 border border-[var(--line)] bg-[var(--bg-input)] px-3 py-2 font-mono text-xs text-muted-foreground">
            {message}
          </p>
          <div className="mt-6 flex items-center justify-center gap-2.5">
            <Button variant="secondary" onClick={() => window.location.reload()}>
              <RotateCcw className="h-4 w-4" />
              刷新页面
            </Button>
            <Link
              to="/"
              className="btn-signal inline-flex h-9 items-center rounded-[2px] px-4 text-xs sm:text-sm"
            >
              返回首页
            </Link>
          </div>
        </div>
      </Card>
    </div>
  )
}
