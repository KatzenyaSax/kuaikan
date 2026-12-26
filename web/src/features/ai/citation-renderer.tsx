import { memo } from 'react'
import { Link } from 'react-router'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import { ExternalLink } from 'lucide-react'

const REMARK_PLUGINS = [remarkGfm]

export type CitationItem = {
  n: number
  postId?: string | null | undefined
  noteId?: string | null | undefined
  sourceType?: 'POST' | 'NOTE' | 'FAVORITE' | 'MY_POST' | string | undefined
  title: string
  communityName: string
  authorNickname: string
}

function sourceBadge(sourceType?: string): { label: string; cls: string } {
  switch (sourceType) {
    case 'NOTE':
      return {
        label: '知识库',
        cls: 'bg-[var(--color-primary-soft)] text-primary',
      }
    case 'FAVORITE':
      return {
        label: '我的收藏',
        cls: 'bg-[var(--color-warning-soft)] text-warning',
      }
    case 'MY_POST':
      return {
        label: '我的帖子',
        cls: 'bg-[var(--color-success-soft)] text-success',
      }
    default:
      return {
        label: '社区帖子',
        cls: 'bg-[var(--bg-surface-hover)] text-secondary-foreground',
      }
  }
}

export function sanitizeCitationsText(text: string, citations: readonly CitationItem[]): string {
  if (!text) return ''
  const validSet = new Set(citations.map((c) => c.n))
  return text.replace(/\[\^(\d+)\]/g, (_full, numStr: string) => {
    const num = Number(numStr)
    return validSet.has(num) ? `[#${numStr}]` : ''
  })
}

export const CitationAnswer = memo(function CitationAnswer({
  content,
  citations,
  streaming,
}: {
  content: string
  citations: readonly CitationItem[]
  streaming?: boolean | undefined
}) {
  const rendered = streaming ? content : sanitizeCitationsText(content, citations)

  return (
    <div className="space-y-2.5">
      <div className="prose-aurora text-sm leading-relaxed break-words">
        <ReactMarkdown remarkPlugins={REMARK_PLUGINS}>{rendered}</ReactMarkdown>
      </div>

      {citations.length > 0 && (
        <div className="space-y-1.5 pt-1">
          <div className="font-mono text-[10px] font-bold tracking-wider text-muted-foreground uppercase">
            参考来源
          </div>
          <div className="grid gap-1">
            {citations.map((c) => {
              const badge = sourceBadge(c.sourceType)
              const isNote = c.sourceType === 'NOTE' && Boolean(c.noteId)
              const href = isNote
                ? `/me?tab=notes&noteId=${encodeURIComponent(c.noteId!)}`
                : c.communityName && c.postId
                  ? `/c/${encodeURIComponent(c.communityName)}/p/${encodeURIComponent(c.postId)}`
                  : undefined
              const key = `${c.sourceType ?? 'POST'}-${c.postId ?? c.noteId ?? ''}-${String(c.n)}`
              const inner = (
                <div className="flex items-start justify-between gap-2 border border-[var(--line)] bg-[var(--bg-input)] px-2.5 py-2 text-xs transition-colors hover:border-[var(--accent)] hover:bg-[var(--bg-surface-hover)]">
                  <div className="min-w-0 flex-1">
                    <div className="flex items-center gap-1.5 font-semibold text-foreground">
                      <span className="inline-flex h-4 min-w-4 shrink-0 items-center justify-center bg-[var(--accent)] px-1 font-mono text-[10px] font-bold text-[var(--accent-fg)]">
                        {String(c.n)}
                      </span>
                      <span
                        data-testid="ai-citation-source"
                        className={`shrink-0 px-1.5 py-0.5 font-mono text-[10px] font-bold ${badge.cls}`}
                      >
                        [{badge.label}]
                      </span>
                      <span className="truncate">{c.title}</span>
                    </div>
                    <div className="mt-0.5 truncate font-mono text-[10px] text-muted-foreground">
                      {isNote ? (
                        '知识库 · 完全私密'
                      ) : (
                        <>
                          {c.communityName ? `#${c.communityName}` : ''}
                          {c.communityName && c.authorNickname ? ' · ' : ''}
                          {c.authorNickname}
                        </>
                      )}
                    </div>
                  </div>
                  {href && <ExternalLink className="mt-0.5 h-3.5 w-3.5 shrink-0 text-muted-foreground" />}
                </div>
              )

              return href ? (
                <Link key={key} to={href} data-testid="ai-citation-card">
                  {inner}
                </Link>
              ) : (
                <div key={key} data-testid="ai-citation-card">
                  {inner}
                </div>
              )
            })}
          </div>
        </div>
      )}
    </div>
  )
})
