/**
 * 四套中英文混排字体气质方案（按需懒加载 + unicode-range 切片，默认零外部字体阻塞）：
 * - sans      工业无衬线（零延迟系统级排版）
 * - editorial 刊物宋体（思源宋体标题 × 现代黑体正文）
 * - wenkai    手稿文楷（霞鹜文楷全站阅读）
 * - smiley    先锋海报（得意黑斜体张力标题）
 */

export type FontPresetId = 'sans' | 'editorial' | 'wenkai' | 'smiley'

export type FontPreset = {
  id: FontPresetId
  name: string
  tag: string
  sample: string
  stylesheetUrl?: string
  displayFamily: string
  bodyFamily: string
  displayTracking: string
}

const SYSTEM_SANS =
  '"Inter", "SF Pro Text", "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei", system-ui, -apple-system, sans-serif'

export const FONT_PRESETS: readonly FontPreset[] = [
  {
    id: 'sans',
    name: '工业黑体',
    tag: '0 KB 零延迟',
    sample: '清晰利落 · 2026',
    displayFamily: `"Space Grotesk", "SF Pro Display", ${SYSTEM_SANS}`,
    bodyFamily: SYSTEM_SANS,
    displayTracking: '-0.035em',
  },
  {
    id: 'editorial',
    name: '刊物宋体',
    tag: '纸媒锐度',
    sample: '深度思辨 · 2026',
    stylesheetUrl:
      'https://fonts.googleapis.com/css2?family=Noto+Serif+SC:wght@600;700;900&display=swap',
    displayFamily: '"Noto Serif SC", "Songti SC", "STSong", Georgia, serif',
    bodyFamily: SYSTEM_SANS,
    displayTracking: '-0.01em',
  },
  {
    id: 'wenkai',
    name: '霞鹜文楷',
    tag: '温润手稿',
    sample: '字里行间 · 2026',
    stylesheetUrl: 'https://fontsapi.zeoseven.com/292/main/result.css',
    displayFamily: '"LXGW WenKai", "Kaiti SC", "STKaiti", serif',
    bodyFamily: `"LXGW WenKai", ${SYSTEM_SANS}`,
    displayTracking: '0.005em',
  },
  {
    id: 'smiley',
    name: '海报得意黑',
    tag: '海报张力',
    sample: '高能讨论 · 2026',
    stylesheetUrl:
      'https://cdn.jsdelivr.net/npm/@chinese-fonts/dyh/dist/SmileySans-Oblique/result.css',
    displayFamily: `"Smiley Sans Oblique", "Space Grotesk", ${SYSTEM_SANS}`,
    bodyFamily: SYSTEM_SANS,
    displayTracking: '0.02em',
  },
]

export function getFontPresetById(id: string | null | undefined): FontPreset {
  return FONT_PRESETS.find((f) => f.id === id) ?? FONT_PRESETS[0]!
}

export function ensureFontStylesheet(preset: FontPreset) {
  if (typeof document === 'undefined' || !preset.stylesheetUrl) return
  const attr = `data-kuaikan-font="${preset.id}"`
  if (document.head.querySelector(`link[${attr}]`)) return

  const link = document.createElement('link')
  link.rel = 'stylesheet'
  link.href = preset.stylesheetUrl
  link.setAttribute('data-kuaikan-font', preset.id)
  document.head.appendChild(link)
}
