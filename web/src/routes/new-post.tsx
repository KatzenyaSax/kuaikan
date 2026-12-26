import { Suspense, lazy, useDeferredValue, useRef, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router'
import ReactMarkdown from 'react-markdown'
import remarkGfm from 'remark-gfm'
import {
  ArrowLeft,
  Bold,
  Code,
  Columns2,
  Eye,
  Heading2,
  Italic,
  Link2,
  List,
  Quote,
  Send,
} from 'lucide-react'
import { useCommunityDetail } from '@/features/community/api'
import { useCreatePost } from '@/features/content/api'
import { ApiError } from '@/shared/api/api-error'
import { Button } from '@/shared/ui/button'
import { Input, Textarea } from '@/shared/ui/field'
import { Segmented } from '@/shared/ui/segmented'

const REMARK_PLUGINS = [remarkGfm]

const AiComposeBar = lazy(() =>
  import('@/features/ai/ai-compose-bar').then((m) => ({ default: m.AiComposeBar })),
)

type StudioMode = 'split' | 'write' | 'preview'

const MAX_TITLE = 120
const MAX_BODY = 20000

const TOOLBAR_ITEMS = [
  { icon: Heading2, label: '二级标题', before: '\n## ', after: '\n', placeholder: '小节标题' },
  { icon: Bold, label: '加粗', before: '**', after: '**', placeholder: '加粗文字' },
  { icon: Italic, label: '斜体', before: '*', after: '*', placeholder: '斜体文字' },
  { icon: Quote, label: '引用', before: '\n> ', after: '\n', placeholder: '引用内容' },
  { icon: Code, label: '代码块', before: '\n```\n', after: '\n```\n', placeholder: 'code here' },
  { icon: List, label: '列表', before: '\n- ', after: '', placeholder: '列表项' },
  { icon: Link2, label: '链接', before: '[', after: '](https://)', placeholder: '链接文字' },
] as const

export function NewPostPage() {
  const { name } = useParams()
  const communityName = name ?? ''
  const navigate = useNavigate()

  const detail = useCommunityDetail(communityName)
  const createPost = useCreatePost()

  const [title, setTitle] = useState('')
  const [body, setBody] = useState('')
  const deferredBody = useDeferredValue(body)
  const [mode, setMode] = useState<StudioMode>(() => window.matchMedia('(min-width: 1024px)').matches ? 'split' : 'write')
  const [error, setError] = useState<string | null>(null)
  const bodyRef = useRef<HTMLTextAreaElement | null>(null)

  const insertSnippet = (before: string, after = '', placeholder = '') => {
    const el = bodyRef.current
    if (!el) {
      setBody((prev) => `${prev}${before}${placeholder}${after}`)
      return
    }
    const start = el.selectionStart
    const end = el.selectionEnd
    const selected = body.slice(start, end) || placeholder
    const next = body.slice(0, start) + before + selected + after + body.slice(end)
    setBody(next)
    window.requestAnimationFrame(() => {
      el.focus()
      const caretStart = start + before.length
      el.setSelectionRange(caretStart, caretStart + selected.length)
    })
  }

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault()
    setError(null)
    const communityId = detail.data?.id
    if (!communityId) {
      setError('社群信息尚未加载完成，请稍后重试')
      return
    }
    const cleanTitle = title.trim()
    const cleanBody = body.trim()
    if (!cleanTitle) {
      setError('请输入帖子标题')
      return
    }
    if (!cleanBody) {
      setError('请输入帖子正文')
      return
    }

    createPost.mutate(
      { communityId, title: cleanTitle, body: cleanBody },
      {
        onSuccess: (created) => {
          const id = created.id
          if (id) {
            void navigate(`/c/${encodeURIComponent(communityName)}/p/${encodeURIComponent(id)}`)
          } else {
            void navigate(`/c/${encodeURIComponent(communityName)}`)
          }
        },
        onError: (err) => {
          setError(err instanceof ApiError ? err.message : '发帖失败，请确认已加入该社群')
        },
      },
    )
  }

  const titleRatio = Math.min(1, title.length / MAX_TITLE)
  const bodyRatio = Math.min(1, body.length / MAX_BODY)

  return (
    <div data-testid="new-post-page" className="mx-auto max-w-6xl space-y-5">
      {/* 顶部写作台头 */}
      <header className="flex flex-wrap items-center justify-between gap-4 border-b border-[var(--line)] pb-4">
        <div className="flex items-center gap-3">
          <Link
            to={`/c/${encodeURIComponent(communityName)}`}
            className="inline-flex h-9 w-9 items-center justify-center border border-[var(--line-strong)] bg-[var(--bg-surface)] text-secondary-foreground transition-colors hover:border-[var(--accent)] hover:text-foreground"
            aria-label="返回社群"
          >
            <ArrowLeft className="h-4 w-4" />
          </Link>
          <div>
            <span className="signal-kicker">
              发帖 · {detail.data?.name ?? communityName}
            </span>
            <h1 className="font-display text-xl font-bold tracking-tight text-foreground sm:text-2xl">
              发布新帖
            </h1>
          </div>
        </div>

        <Segmented
          size="sm"
          value={mode}
          onChange={setMode}
          options={[
            { value: 'write', label: '写作' },
            { value: 'split', label: '双栏' },
            { value: 'preview', label: '预览' },
          ]}
        />
      </header>

      <form onSubmit={handleSubmit} className="space-y-4">
        {/* 标题模块 */}
        <div className="border border-[var(--line-strong)] bg-[var(--bg-surface)]">
          <div className="flex items-center justify-between border-b border-[var(--line)] bg-[var(--bg-input)] px-4 py-2 font-mono text-[11px] text-muted-foreground">
            <label htmlFor="new-post-title" className="font-semibold text-secondary-foreground uppercase">
              帖子标题
            </label>
            <span className="tabular-nums">
              {String(title.length)} / {String(MAX_TITLE)}
            </span>
          </div>
          <Input
            id="new-post-title"
            data-testid="field-post-title"
            value={title}
            onChange={(e) => setTitle(e.target.value)}
            placeholder="起一个清晰、有信息量的标题…"
            maxLength={MAX_TITLE}
            className="h-13 border-0 bg-transparent px-4 font-display text-lg font-bold focus:ring-0"
            required
          />
          <div className="h-[2px] w-full overflow-hidden bg-[var(--line)]">
            <div
              className="h-full origin-left transition-transform duration-150"
              style={{
                transform: `scaleX(${String(titleRatio)})`,
                backgroundColor: 'var(--ink)',
              }}
            />
          </div>
        </div>

        {/* 编辑 + 实时预览双栏画布 */}
        <div
          className={
            mode === 'split'
              ? 'hairline-grid lg:grid-cols-2'
              : 'border border-[var(--line-strong)]'
          }
        >
          {mode !== 'preview' && (
            <div className="flex flex-col bg-[var(--bg-surface)]">
              <div className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--line)] bg-[var(--bg-input)] px-3 py-2">
                <div className="flex flex-wrap items-center gap-0.5">
                  {TOOLBAR_ITEMS.map((tool) => (
                    <button
                      key={tool.label}
                      type="button"
                      title={tool.label}
                      onClick={() => insertSnippet(tool.before, tool.after, tool.placeholder)}
                      className="inline-flex h-7 w-7 cursor-pointer items-center justify-center text-secondary-foreground transition-colors hover:bg-[var(--bg-surface-hover)] hover:text-primary"
                    >
                      <tool.icon className="h-3.5 w-3.5" />
                    </button>
                  ))}
                </div>
                <span className="tabular-nums font-mono text-[11px] text-muted-foreground">
                  {String(body.length)} / {String(MAX_BODY)}
                </span>
              </div>

              <div className="flex-1 space-y-3 p-4">
                <Suspense fallback={null}>
                  <AiComposeBar
                    variant="post"
                    draft={body.trim() ? body : title}
                    onReplace={(text) => setBody(text)}
                    onInsert={(text) => setBody((prev) => (prev ? `${prev}\n\n${text}` : text))}
                  />
                </Suspense>
                <Textarea
                  ref={bodyRef}
                  data-testid="field-post-body"
                  value={body}
                  onChange={(e) => setBody(e.target.value)}
                  placeholder="写下正文，支持 Markdown 排版。"
                  rows={8}
                  maxLength={MAX_BODY}
                  className="min-h-[180px] lg:min-h-[380px] border-0 bg-transparent p-0 font-display text-base leading-relaxed focus:ring-0"
                  required
                />
              </div>

              <div className="h-[2px] w-full overflow-hidden bg-[var(--line)]">
                <div
                  className="h-full origin-left transition-transform duration-150"
                  style={{
                    transform: `scaleX(${String(bodyRatio)})`,
                    backgroundColor: 'var(--ink)',
                  }}
                />
              </div>
            </div>
          )}

          {mode !== 'write' && (
            <div className="flex flex-col bg-[var(--bg-surface)]">
              <div className="flex items-center justify-between border-b border-[var(--line)] bg-[var(--bg-input)] px-4 py-2.5 font-mono text-[11px] font-semibold text-secondary-foreground uppercase">
                <span className="inline-flex items-center gap-1.5">
                  {mode === 'split' ? (
                    <Columns2 className="h-3.5 w-3.5 text-primary" />
                  ) : (
                    <Eye className="h-3.5 w-3.5 text-primary" />
                  )}
                  预览
                </span>
                <span className="text-[10px] text-muted-foreground">Markdown</span>
              </div>

              <div className="min-h-[180px] lg:min-h-[380px] flex-1 overflow-y-auto p-4">
                {title.trim() && (
                  <h2 className="mb-4 border-b border-[var(--line)] pb-3 font-display text-2xl font-bold text-foreground">
                    {title}
                  </h2>
                )}
                {deferredBody.trim() ? (
                  <div className="prose-aurora">
                    <ReactMarkdown remarkPlugins={REMARK_PLUGINS}>{deferredBody}</ReactMarkdown>
                  </div>
                ) : (
                  <p className="py-16 text-center font-mono text-xs text-muted-foreground">
                    输入正文后，可在这里查看排版。
                  </p>
                )}
              </div>
            </div>
          )}
        </div>

        {error && (
          <p
            data-testid="new-post-error"
            className="border border-danger/45 bg-[var(--color-danger-soft)] px-4 py-3 text-sm font-medium text-danger"
          >
            {error}
          </p>
        )}

        <div className="flex items-center justify-between gap-3 pt-1">
          <Link
            to={`/c/${encodeURIComponent(communityName)}`}
            className="font-mono text-xs font-medium text-muted-foreground hover:text-foreground"
          >
            ← 放弃草稿并返回
          </Link>
          <Button
            type="submit"
            size="lg"
            data-testid="btn-submit-post"
            disabled={createPost.isPending}
          >
            <Send className="h-4 w-4" />
            {createPost.isPending ? '正在发布…' : '发布帖子'}
          </Button>
        </div>
      </form>
    </div>
  )
}
