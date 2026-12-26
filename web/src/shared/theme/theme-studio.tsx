import { useEffect } from 'react'
import { Check, Moon, SlidersHorizontal, Sun, Type } from 'lucide-react'
import { ensureFontStylesheet, FONT_PRESETS } from '@/shared/theme/font-presets'
import { THEME_PRESETS } from '@/shared/theme/theme-presets'
import { useTheme } from '@/shared/theme/theme-store'
import { Segmented } from '@/shared/ui/segmented'
import { Sheet } from '@/shared/ui/sheet'
import { cn } from '@/shared/lib/cn'

export function ThemeStudioSheet({
  open,
  onClose,
}: {
  open: boolean
  onClose: () => void
}) {
  const mode = useTheme((s) => s.mode)
  const setMode = useTheme((s) => s.setMode)
  const presetId = useTheme((s) => s.presetId)
  const setPreset = useTheme((s) => s.setPreset)
  const fontId = useTheme((s) => s.fontId)
  const setFont = useTheme((s) => s.setFont)
  const followCommunity = useTheme((s) => s.followCommunity)
  const setFollowCommunity = useTheme((s) => s.setFollowCommunity)

  useEffect(() => {
    if (!open) return
    for (const f of FONT_PRESETS) ensureFontStylesheet(f)
  }, [open])

  return (
    <Sheet
      open={open}
      onClose={onClose}
      side="right"
      testId="theme-studio-sheet"
      title={
        <span className="inline-flex items-center gap-2">
          <SlidersHorizontal className="h-4 w-4 text-primary" />
          <span>视觉系统控制台</span>
        </span>
      }
      subtitle="CALIBRATION // 极性 · 信号色系 · 刊物字体"
    >
      <div className="space-y-6">
        {/* 1. 明暗极性 */}
        <div className="space-y-2.5">
          <div className="flex items-center justify-between">
            <span className="font-mono text-[11px] font-semibold tracking-widest text-muted-foreground uppercase">
              01 / POLARITY
            </span>
            <span className="inline-flex items-center gap-1.5 font-mono text-[11px] text-muted-foreground">
              {mode === 'dark' ? (
                <>
                  <Moon className="h-3 w-3 text-primary" /> OBSIDIAN DARK
                </>
              ) : (
                <>
                  <Sun className="h-3 w-3 text-primary" /> ARCHIVAL PAPER
                </>
              )}
            </span>
          </div>

          <Segmented
            value={mode}
            onChange={setMode}
            className="grid w-full grid-cols-2"
            options={[
              { value: 'dark', label: '暗色模式', testId: 'theme-mode-dark' },
              { value: 'light', label: '亮色模式', testId: 'theme-mode-light' },
            ]}
          />
        </div>

        {/* 2. 字体气质 */}
        <div className="space-y-2.5">
          <span className="inline-flex items-center gap-1.5 font-mono text-[11px] font-semibold tracking-widest text-muted-foreground uppercase">
            <Type className="h-3 w-3 text-primary" />
            02 / TYPOGRAPHY ({String(FONT_PRESETS.length)})
          </span>

          <div className="hairline-grid grid-cols-2">
            {FONT_PRESETS.map((f) => {
              const active = f.id === fontId
              return (
                <button
                  key={f.id}
                  type="button"
                  data-testid={`font-preset-${f.id}`}
                  onClick={() => setFont(f.id)}
                  className={cn(
                    'flex cursor-pointer flex-col gap-1.5 p-3 text-left transition-colors',
                    active
                      ? 'bg-[var(--color-primary-soft)]'
                      : 'bg-[var(--bg-surface)] hover:bg-[var(--bg-surface-hover)]',
                  )}
                >
                  <div className="flex items-center justify-between gap-1">
                    <span className="text-xs font-bold text-foreground">{f.name}</span>
                    {active ? (
                      <Check className="h-3.5 w-3.5 shrink-0 text-primary stroke-[2.75]" />
                    ) : (
                      <span className="font-mono text-[10px] text-muted-foreground">{f.tag}</span>
                    )}
                  </div>
                  <p
                    className="truncate text-sm font-semibold text-secondary-foreground"
                    style={{ fontFamily: f.displayFamily }}
                  >
                    {f.sample}
                  </p>
                </button>
              )
            })}
          </div>
        </div>

        {/* 3. 信号配色方案 */}
        <div className="space-y-2.5">
          <span className="font-mono text-[11px] font-semibold tracking-widest text-muted-foreground uppercase">
            03 / SIGNAL PALETTE ({String(THEME_PRESETS.length)})
          </span>

          <div className="hairline-grid grid-cols-1">
            {THEME_PRESETS.map((p) => {
              const active = p.id === presetId
              const tokens = mode === 'dark' ? p.dark : p.light

              return (
                <button
                  key={p.id}
                  type="button"
                  data-testid={`theme-preset-${p.id}`}
                  onClick={() => setPreset(p.id)}
                  className={cn(
                    'group flex w-full cursor-pointer flex-col gap-2.5 p-3.5 text-left transition-colors',
                    active
                      ? 'bg-[var(--color-primary-soft)]'
                      : 'bg-[var(--bg-surface)] hover:bg-[var(--bg-surface-hover)]',
                  )}
                >
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                      <span className="font-mono text-[10px] font-semibold text-muted-foreground">
                        {p.code}
                      </span>
                      <span className="font-display text-sm font-bold text-foreground">
                        {p.name}
                      </span>
                      <span className="border border-[var(--line-strong)] px-1.5 py-0.5 font-mono text-[10px] text-secondary-foreground">
                        {p.tag}
                      </span>
                    </div>

                    {active ? (
                      <span
                        className="flex h-5 w-5 items-center justify-center"
                        style={{ backgroundColor: tokens.accent, color: tokens.accentFg }}
                      >
                        <Check className="h-3 w-3 stroke-[3]" />
                      </span>
                    ) : (
                      <div className="flex items-center gap-1">
                        {p.swatches.map((hex, i) => (
                          <span
                            key={i}
                            className="h-3.5 w-3.5 border border-[var(--line-strong)]"
                            style={{ backgroundColor: hex }}
                          />
                        ))}
                      </div>
                    )}
                  </div>

                  {/* 精密色卡预览条 */}
                  <div
                    className="flex items-center justify-between border border-[var(--line-strong)] px-3 py-2"
                    style={{ backgroundColor: tokens.canvas }}
                  >
                    <div className="flex items-center gap-2">
                      <span className="h-2 w-8" style={{ backgroundColor: tokens.accent }} />
                      <span
                        className="h-2 w-12 opacity-30"
                        style={{ backgroundColor: mode === 'dark' ? '#F4F4F0' : '#101114' }}
                      />
                    </div>
                    <span
                      className="px-2 py-0.5 font-mono text-[10px] font-bold uppercase"
                      style={{ backgroundColor: tokens.accent, color: tokens.accentFg }}
                    >
                      ACT
                    </span>
                  </div>

                  <p className="text-xs leading-relaxed text-muted-foreground">{p.description}</p>
                </button>
              )
            })}
          </div>
        </div>

        {/* 4. 社群动态主色联动 */}
        <div className="border border-[var(--line)] bg-[var(--bg-input)] p-4">
          <div className="flex items-start justify-between gap-3">
            <div className="space-y-1">
              <p className="text-xs font-bold tracking-wide text-foreground uppercase">
                社群主色联动
              </p>
              <p className="text-xs leading-relaxed text-muted-foreground">
                开启后进入具体社群时自动同步该社群的专属信号色；关闭则全站严格锁定当前配色。
              </p>
            </div>
            <button
              type="button"
              role="switch"
              aria-checked={followCommunity}
              data-testid="toggle-follow-community"
              onClick={() => setFollowCommunity(!followCommunity)}
              className={cn(
                'relative mt-0.5 inline-flex h-6 w-11 shrink-0 cursor-pointer items-center border transition-colors',
                followCommunity
                  ? 'border-[var(--accent)] bg-[var(--accent)]'
                  : 'border-[var(--line-strong)] bg-[var(--bg-surface)]',
              )}
            >
              <span
                className={cn(
                  'inline-block h-4 w-4 transition-transform',
                  followCommunity
                    ? 'translate-x-5.5 bg-[var(--accent-fg)]'
                    : 'translate-x-0.5 bg-[var(--fg-muted)]',
                )}
              />
            </button>
          </div>
        </div>
      </div>
    </Sheet>
  )
}
