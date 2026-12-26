import { Suspense, lazy } from 'react'
import { REFETCH_SECONDS } from '@/features/status/api'
import { ServiceStatusGrid } from '@/features/status/service-status-grid'
import { MqPanel } from '@/features/devtools/mq-panel'
import { SentinelPanel } from '@/features/devtools/sentinel-panel'
import { Button } from '@/shared/ui/button'
import { Card, CardDescription } from '@/shared/ui/card'

const AiSpikePanel = lazy(() =>
  import('@/features/devtools/ai-spike-panel').then((m) => ({ default: m.AiSpikePanel })),
)

export function TestPage() {
  return (
    <div className="mx-auto max-w-6xl space-y-8">
      <header className="space-y-1.5 border-b border-[var(--line)] pb-5">
        <span className="signal-kicker">
          <span className="animate-kk-pulse h-2 w-2 bg-success" />
          系统诊断
        </span>
        <h1 className="font-display text-2xl font-bold tracking-tight text-foreground sm:text-3xl">
          微服务诊断台
        </h1>
        <p className="max-w-3xl text-xs leading-relaxed text-muted-foreground">
          非产品功能，仅用于端到端链路验活。服务状态每 {REFETCH_SECONDS} 秒刷新一次；
          同源路径拿到全部容器主机名即验证 nginx → gateway → 微服务路由链路畅通。
        </p>
      </header>

      <section className="space-y-3">
        <h2 className="font-mono text-xs font-bold tracking-widest text-muted-foreground uppercase">
          服务状态
        </h2>
        <ServiceStatusGrid />
      </section>

      <section className="grid gap-4 lg:grid-cols-2">
        <MqPanel />
        <SentinelPanel />
      </section>

      <section className="space-y-3">
        <Suspense fallback={null}>
          <AiSpikePanel />
        </Suspense>
      </section>

      <section className="space-y-3">
        <h2 className="font-mono text-xs font-bold tracking-widest text-muted-foreground uppercase">
          界面组件
        </h2>
        <UiAtomsCard />
      </section>

      <ErrorBoundaryDemo />
    </div>
  )
}

function UiAtomsCard() {
  return (
    <Card className="space-y-3">
      <CardDescription>
        三个按钮依次是 primary / outline / ghost，用于检查按钮的基础样式。
      </CardDescription>
      <div className="flex flex-wrap gap-2.5">
        <Button>主要按钮</Button>
        <Button variant="outline">描边</Button>
        <Button variant="ghost" size="sm">
          幽灵
        </Button>
      </div>
    </Card>
  )
}

/**
 * ErrorBoundary 只在 dev 下可触发。
 * 守卫必须直接引用 import.meta.env.DEV，确保生产包摇掉 '/__error-demo'（verify-p05 L1）。
 */
function ErrorBoundaryDemo() {
  if (!import.meta.env.DEV) {
    return null
  }
  return (
    <section className="space-y-3">
      <h2 className="font-mono text-xs font-bold tracking-widest text-muted-foreground uppercase">
        错误边界（仅开发环境）
      </h2>
      <Card className="space-y-3">
        <CardDescription>
          仅在 dev 构建存在。点击后应进入 ErrorBoundary 兜底页而不是白屏。
        </CardDescription>
        <div>
          <Button
            variant="outline"
            size="sm"
            onClick={() => {
              window.location.assign('/__error-demo')
            }}
          >
            触发 ErrorBoundary
          </Button>
        </div>
      </Card>
    </section>
  )
}
