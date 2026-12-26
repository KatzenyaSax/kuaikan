import { useState } from 'react'
import { api } from '@/shared/api/client'
import type { OkData } from '@/shared/api/typed'
import { Button } from '@/shared/ui/button'
import { Card, CardDescription, CardTitle } from '@/shared/ui/card'

type SendResult = OkData<'userSendMq'>
type MqStatusResult = OkData<'userMqStatus'>

const POLL_INTERVAL_MS = 300
const MAX_POLLS = 40

function isReceived(status: MqStatusResult): boolean {
  const consumer = status['consumer']
  if (typeof consumer !== 'object' || consumer === null) return false
  return (consumer as Record<string, unknown>)['received'] === true
}

export function MqPanel() {
  const [lines, setLines] = useState<string[]>(['尚未发送'])
  const [busy, setBusy] = useState(false)

  const run = async () => {
    setBusy(true)
    const started = performance.now()
    setLines(['发送中…'])
    try {
      const sent = await api.post<SendResult>('/api/user/ping/mq')
      const log = [
        `POST /api/user/ping/mq`,
        `traceId    = ${sent.traceId}`,
        `sendStatus = ${sent.sendStatus}`,
        `msgId      = ${sent.msgId}`,
        '',
        '轮询消费结果（Feign 回查 community-service 台账）：',
      ]
      setLines([...log])

      for (let i = 1; i <= MAX_POLLS; i += 1) {
        await new Promise((r) => setTimeout(r, POLL_INTERVAL_MS))
        const status = await api.get<MqStatusResult>(`/api/user/ping/mq/${sent.traceId}`)
        const received = isReceived(status)
        log.push(`  [${String(i).padStart(2)}] received=${String(received)}`)
        setLines([...log])
        if (received) {
          log.push('', `✓ 端到端耗时 ${String(Math.round(performance.now() - started))} ms`)
          setLines([...log])
          setBusy(false)
          return
        }
      }
      log.push('', '✗ 12 秒内未被消费')
      setLines([...log])
    } catch (err) {
      setLines((prev) => [...prev, '', `✗ ${err instanceof Error ? err.message : String(err)}`])
    } finally {
      setBusy(false)
    }
  }

  return (
    <Card className="space-y-3">
      <CardTitle>RocketMQ 端到端</CardTitle>
      <CardDescription>
        user-service 发 → broker → community-service 收 → 经 Feign 回查消费台账。
      </CardDescription>
      <div>
        <Button variant="outline" size="sm" onClick={run} disabled={busy} data-testid="btn-mq">
          {busy ? '追踪中…' : '发一条消息并追踪'}
        </Button>
      </div>
      <pre className="max-h-56 overflow-auto border border-[var(--line)] bg-[var(--bg-input)] p-3 font-mono text-[11px] leading-relaxed text-secondary-foreground">
        {lines.join('\n')}
      </pre>
    </Card>
  )
}
