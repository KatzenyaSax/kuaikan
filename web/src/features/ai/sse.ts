// 流式回答与诊断面板使用相同的 SSE 分帧规则，未收完的帧留给下一批。
export async function* readAiEvents(body: ReadableStream<Uint8Array>) {
  const reader = body.getReader()
  const decoder = new TextDecoder()
  let buf = ''

  for (;;) {
    const { value, done } = await reader.read()
    if (done) break
    buf += decoder.decode(value, { stream: true }).replace(/\r\n/g, '\n')
    const frames = buf.split('\n\n')
    buf = frames.pop() ?? ''

    for (const frame of frames) {
      if (!frame.trim() || frame.trim().startsWith(':')) continue
      const name = /^event:\s*(.+)$/m.exec(frame)?.[1]?.trim() ?? 'message'
      const rawData = frame
        .split('\n')
        .filter((l) => l.startsWith('data:'))
        .map((l) => l.slice(5).trimStart())
        .join('\n')
      yield { name, rawData }
    }
  }
}
