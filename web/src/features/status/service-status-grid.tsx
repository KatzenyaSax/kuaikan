import type { UseQueryResult } from '@tanstack/react-query'
import type { ProbeResult, ServiceDef } from '@/features/status/api'
import { SERVICE_DEFS, useServiceProbes } from '@/features/status/api'
import { cn } from '@/shared/lib/cn'
import { Skeleton } from '@/shared/ui/skeleton'

type CardState = 'ok' | 'error' | 'loading'

function stateOf(query: UseQueryResult<ProbeResult> | undefined): CardState {
  if (!query || query.isPending) return 'loading'
  if (query.isError) return 'error'
  return 'ok'
}

function errorMessageOf(query: UseQueryResult<ProbeResult> | undefined): string {
  const err: unknown = query?.error
  if (err instanceof Error) return err.message
  return '未知错误'
}

function StatusCard({
  def,
  query,
}: {
  def: ServiceDef
  query: UseQueryResult<ProbeResult> | undefined
}) {
  const state = stateOf(query)
  const data = query?.data

  return (
    <div
      className={cn(
        'relative border-r border-b border-[var(--line)] border-l-[3px] bg-[var(--bg-surface)] p-4',
        state === 'ok' && 'border-l-success',
        state === 'error' && 'border-l-danger',
        state === 'loading' && 'border-l-warning',
      )}
    >
      <div className="flex items-center justify-between gap-2">
        <h3 className="font-mono text-xs font-bold tracking-wider text-foreground uppercase">
          {def.label}
        </h3>
        <span
          className={cn(
            'px-1.5 py-0.5 font-mono text-[10px] font-bold',
            state === 'ok' && 'bg-[var(--color-success-soft)] text-success',
            state === 'error' && 'bg-[var(--color-danger-soft)] text-danger',
            state === 'loading' && 'bg-[var(--color-warning-soft)] text-warning',
          )}
        >
          {state === 'ok' ? 'UP' : state === 'error' ? 'DOWN' : '…'}
        </span>
      </div>

      {state === 'loading' ? (
        <div className="mt-3 space-y-2">
          <Skeleton className="h-3 w-2/3" />
          <Skeleton className="h-3 w-1/2" />
          <Skeleton className="h-3 w-1/3" />
        </div>
      ) : null}

      {state === 'error' ? (
        <p className="mt-3 font-mono text-xs text-danger">{errorMessageOf(query)}</p>
      ) : null}

      {state === 'ok' && data ? (
        <dl className="mt-3 space-y-1 font-mono text-[11px]">
          <div className="flex justify-between gap-3">
            <dt className="text-muted-foreground">HOST</dt>
            <dd className="truncate text-foreground">{data.host}</dd>
          </div>
          <div className="flex justify-between gap-3">
            <dt className="text-muted-foreground">PORT</dt>
            <dd className="tabular-nums text-foreground">{data.port}</dd>
          </div>
          <div className="flex justify-between gap-3">
            <dt className="text-muted-foreground">LATENCY</dt>
            <dd className={cn('tabular-nums font-bold', data.latencyMs > 300 ? 'text-warning' : 'text-success')}>
              {data.latencyMs} ms
            </dd>
          </div>
        </dl>
      ) : null}
    </div>
  )
}

export function ServiceStatusGrid() {
  const results = useServiceProbes()

  return (
    <div className="grid border-t border-l border-[var(--line)] sm:grid-cols-2 lg:grid-cols-3">
      {SERVICE_DEFS.map((def, index) => (
        <StatusCard key={def.key} def={def} query={results[index]} />
      ))}
    </div>
  )
}
